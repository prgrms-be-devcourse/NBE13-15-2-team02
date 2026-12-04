package com.team02.catservice.cat.service;

import com.team02.catservice.cat.dto.CatUpdateRequest;
import com.team02.catservice.cat.entity.Cat;
import com.team02.catservice.cat.entity.CatAdoptionStatus;
import com.team02.catservice.cat.entity.CatType;
import com.team02.catservice.cat.repository.CatRepository;
import com.team02.catservice.global.exception.BusinessException;
import com.team02.catservice.global.exception.ErrorCode;
import com.team02.catservice.member.entity.Member;
import com.team02.catservice.member.repository.MemberRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 고양이 입양 상태의 동시성 통합 테스트.
 * <p>
 * [단위 테스트와 다른 점]
 * CatServiceTest는 repository를 가짜로 만들어 "락 쿼리를 부르는지"만 본다.
 * 여기서는 실제 DB와 트랜잭션 두 개를 동시에 돌려서, 락이 정말로 규칙을 지키는지 확인한다.
 * <p>
 * [어느 DB에서 도는가]
 * 테스트 전용 설정이 없어서 application.yaml 그대로, 즉 .env의 로컬 MySQL에서 돈다.
 * MySQL이어야 의미가 있다: InnoDB 기본 격리 수준(REPEATABLE READ)에서는 같은 트랜잭션의 일반 SELECT가
 * 처음 읽은 시점의 스냅샷을 다시 보여 준다. H2(기본 READ COMMITTED)에서는 이 문제가 드러나지 않는다.
 * 테스트가 만든 회원·고양이는 끝날 때 지운다.
 * <p>
 * [왜 클래스에 @Transactional을 붙이지 않는가]
 * 테스트에 @Transactional을 붙이면 모든 작업이 하나의 트랜잭션 안에서 돌고 끝에 롤백된다.
 * 다른 스레드는 커밋되지 않은 데이터를 볼 수 없어서, "트랜잭션 두 개가 부딪히는 상황" 자체를 만들 수 없다.
 * 그래서 각 작업이 실제로 커밋되게 두고, 데이터는 @AfterEach에서 직접 지운다.
 * <p>
 * [타이밍을 운에 맡기지 않는 법: CountDownLatch]
 * 스레드 두 개를 그냥 동시에 시작하면 매번 실행 순서가 달라 테스트가 됐다 안 됐다 한다.
 * CountDownLatch로 "A가 여기까지 오면 B 시작", "B가 커밋하면 A 계속"처럼 순서를 정해서,
 * 문제가 생기는 순서를 매번 똑같이 재현한다.
 */
@SpringBootTest
class CatConcurrencyTest {

    private static final String SUCCESS = "SUCCESS";

    @Autowired
    private CatService catService;

    @Autowired
    private CatRepository catRepository;

    @Autowired
    private MemberRepository memberRepository;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private TransactionTemplate tx;
    private ExecutorService pool;
    private Long ownerId;
    private Long catId;

    @BeforeEach
    void setUp() {
        // 코드로 트랜잭션 경계를 정하는 도구. execute 안의 작업이 트랜잭션 하나로 묶여 끝에 커밋된다.
        tx = new TransactionTemplate(transactionManager);
        pool = Executors.newFixedThreadPool(2);

        // 다른 데이터와 겹치지 않도록 아이디·닉네임에 임의 문자열을 붙인다. (둘 다 unique, 20자 이하)
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        Member owner = memberRepository.save(new Member("conc" + suffix, "test-password", "동시성" + suffix));
        ownerId = owner.getId();

        // 입양 공고가 열린(AVAILABLE) 구조묘 한 마리
        Cat cat = Cat.builder().member(owner).name("동시성냥").type(CatType.RESCUED).build();
        cat.openAdoption();
        catId = catRepository.save(cat).getId();
    }

    @AfterEach
    void tearDown() {
        pool.shutdownNow();
        catRepository.deleteById(catId);
        memberRepository.deleteById(ownerId);
    }

    @Test
    @DisplayName("같은 고양이를 두 트랜잭션이 동시에 승인하면 한 건만 RESERVED로 바꾼다")
    void only_one_reservation_wins() throws Exception {
        // 두 스레드가 준비를 마칠 때까지 기다렸다가 같은 순간에 출발시키는 신호
        CountDownLatch start = new CountDownLatch(1);

        Future<Object> first = pool.submit(() -> {
            await(start);
            return attempt(() -> catService.markReserved(catId));
        });
        Future<Object> second = pool.submit(() -> {
            await(start);
            return attempt(() -> catService.markReserved(catId));
        });
        start.countDown();

        // 비관적 락 때문에 늦은 쪽은 먼저 온 쪽이 커밋할 때까지 기다렸다가 RESERVED를 보고 409가 된다.
        assertThat(List.of(result(first), result(second)))
                .containsExactlyInAnyOrder(SUCCESS, ErrorCode.INVALID_ADOPTION_STATUS);
        assertThat(currentStatus()).isEqualTo(CatAdoptionStatus.RESERVED);
    }

    @Test
    @DisplayName("고양이를 먼저 읽어 둔 트랜잭션도 락을 잡은 뒤에는 최신 상태로 검사한다 (승인 흐름 재현)")
    void stale_entity_in_cache_is_refreshed_before_check() throws Exception {
        /*
         * AdoptionService.approveAdoption과 같은 순서를 재현한다.
         * 1. A: 같은 트랜잭션에서 고양이를 먼저 읽는다 (보호자 확인). AVAILABLE이 1차 캐시에 올라간다.
         * 2. B: 다른 신청을 승인해 RESERVED로 바꾸고 커밋한다.
         * 3. A: markReserved를 부른다. 캐시의 낡은 AVAILABLE로 검사하면 두 번째 승인이 통과해 버린다.
         * 기대: A는 최신 상태(RESERVED)를 보고 409로 막혀야 한다.
         */
        CountDownLatch aLoaded = new CountDownLatch(1);
        CountDownLatch bCommitted = new CountDownLatch(1);

        Future<Object> a = pool.submit(() -> attempt(() -> tx.executeWithoutResult(status -> {
            Cat cached = catService.getCat(catId);
            assertThat(cached.getAdoptionStatus()).isEqualTo(CatAdoptionStatus.AVAILABLE);
            aLoaded.countDown();

            await(bCommitted);
            catService.markReserved(catId); // 같은 트랜잭션에 합류(REQUIRED)해서 같은 1차 캐시를 쓴다
        })));

        Future<Object> b = pool.submit(() -> {
            await(aLoaded);
            try {
                return attempt(() -> catService.markReserved(catId)); // 자기 트랜잭션에서 바로 커밋
            } finally {
                bCommitted.countDown(); // B가 실패해도 A가 영원히 기다리지 않도록 finally에서 신호
            }
        });

        assertThat(result(b)).isEqualTo(SUCCESS);
        assertThat(result(a)).isEqualTo(ErrorCode.INVALID_ADOPTION_STATUS);
        assertThat(currentStatus()).isEqualTo(CatAdoptionStatus.RESERVED);
    }

    @Test
    @DisplayName("고양이 정보 수정과 승인이 겹쳐도 수정이 입양 상태를 덮어쓰지 않는다")
    void update_does_not_overwrite_reservation() throws Exception {
        /*
         * Hibernate는 변경 감지로 UPDATE를 보낼 때 바뀐 필드만이 아니라 모든 컬럼을 다시 쓴다.
         * 1. A: 소개 글을 수정한다. 이때 읽은 상태는 AVAILABLE이고, UPDATE는 커밋할 때 나간다.
         * 2. B: 그 사이 승인해서 RESERVED로 바꾸려 한다.
         * 3. A가 커밋하면서 자기가 읽은 AVAILABLE을 다시 쓰면, B의 RESERVED가 사라진다(lost update).
         * 기대: 수정이 락을 잡으면 B는 A가 끝날 때까지 기다렸다가 RESERVED로 바꾼다. 소개 글도 남는다.
         */
        CountDownLatch aUpdated = new CountDownLatch(1);
        CountDownLatch bDone = new CountDownLatch(1);
        CatUpdateRequest request = new CatUpdateRequest(
                null, null, null, null, null, null, "동시 수정 테스트", null, null);

        Future<Object> a = pool.submit(() -> attempt(() -> tx.executeWithoutResult(status -> {
            catService.updateCat(ownerId, catId, request);
            aUpdated.countDown();

            // 락이 없으면 B가 이 사이에 커밋하고 바로 신호를 보낸다.
            // 락이 있으면 B는 A의 커밋을 기다려야 해서 신호가 오지 않고, 2초 뒤 A가 먼저 커밋한다.
            awaitQuietly(bDone, 2);
        })));

        Future<Object> b = pool.submit(() -> {
            await(aUpdated);
            try {
                return attempt(() -> catService.markReserved(catId));
            } finally {
                bDone.countDown();
            }
        });

        assertThat(result(a)).isEqualTo(SUCCESS);
        assertThat(result(b)).isEqualTo(SUCCESS);

        Cat saved = catRepository.findById(catId).orElseThrow();
        assertThat(saved.getAdoptionStatus()).isEqualTo(CatAdoptionStatus.RESERVED);
        assertThat(saved.getDescription()).isEqualTo("동시 수정 테스트");
    }

    // - 메서드 -

    /** 작업을 실행해 성공이면 "SUCCESS", 비즈니스 예외면 그 에러 코드를 돌려준다. 그 밖의 예외는 그대로 던진다. */
    private Object attempt(Runnable work) {
        try {
            work.run();
            return SUCCESS;
        } catch (BusinessException e) {
            return e.getErrorCode();
        }
    }

    /** 다른 스레드의 결과를 기다린다. 30초 안에 안 끝나면 테스트 실패(락 대기가 풀리지 않는 경우 등). */
    private Object result(Future<Object> future) throws Exception {
        return future.get(30, TimeUnit.SECONDS);
    }

    /** 신호를 기다린다. 10초 안에 안 오면 순서가 꼬인 것이므로 실패시킨다. */
    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(10, TimeUnit.SECONDS)) {
                throw new IllegalStateException("신호를 10초 안에 받지 못했습니다.");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    /** 신호를 정해진 시간만 기다린다. 신호가 안 와도 실패가 아니다(락 때문에 상대가 대기 중인 정상 상황). */
    private static void awaitQuietly(CountDownLatch latch, long seconds) {
        try {
            latch.await(seconds, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private CatAdoptionStatus currentStatus() {
        return catRepository.findById(catId).orElseThrow().getAdoptionStatus();
    }
}