package com.team02.catservice.cat.service;

import com.team02.catservice.cat.dto.CatAdoptionStatusRequest;
import com.team02.catservice.cat.dto.CatCreateRequest;
import com.team02.catservice.cat.dto.CatResponse;
import com.team02.catservice.cat.dto.CatUpdateRequest;
import com.team02.catservice.cat.dto.ScoredCatCandidate;
import com.team02.catservice.cat.entity.Cat;
import com.team02.catservice.cat.entity.CatAdoptionStatus;
import com.team02.catservice.cat.entity.CatTag;
import com.team02.catservice.cat.entity.CatType;
import com.team02.catservice.cat.event.CatAdoptionClosedEvent;
import com.team02.catservice.cat.event.CatDeletedEvent;
import com.team02.catservice.cat.event.CatDeletionRequestedEvent;
import com.team02.catservice.cat.repository.CatRepository;
import com.team02.catservice.cat.repository.CatTagRepository;
import com.team02.catservice.global.exception.BusinessException;
import com.team02.catservice.global.exception.ErrorCode;
import com.team02.catservice.member.entity.Member;
import com.team02.catservice.member.service.MemberService;
import com.team02.catservice.tag.dto.TagResponse;
import com.team02.catservice.tag.entity.Tag;
import com.team02.catservice.tag.entity.TagType;
import com.team02.catservice.tag.service.TagService;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.time.Year;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * CatService 단위 테스트
 * 상태 전이 규칙 자체는 CatTest가 검증하므로, 여기서는 서비스가 맡은 일만 본다.
 * - 존재 확인(404) → 본인 확인(403) 순서
 * - 출생연도 검증
 * - 이벤트 발행과 삭제의 순서, 리스너가 막으면 삭제하지 않는지
 * - 상태 변경 전에 락을 걸고 refresh하는지
 * - 추천 후보 조회(추천 성능 개선): 빈 목록 처리, 네이티브 쿼리 결과 변환, 개수 제한
 *   (SQL 자체의 점수 계산·정렬은 DB가 있어야 확인할 수 있어서, 여기서는 서비스가 넘기는 값과 변환만 본다)
 * <p>
 * CatService의 의존성 6개를 모두 @Mock으로 만들고, @InjectMocks가 생성자로 넣어 준다.
 * EntityManager와 ApplicationEventPublisher도 인터페이스라 그대로 가짜로 만들 수 있다.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("고양이 서비스")
class CatServiceTest {

    private static final Long OWNER_ID = 2L;
    private static final Long OTHER_ID = 1L;
    private static final Long CAT_ID = 10L;

    @Mock
    private CatRepository catRepository;

    @Mock
    private CatTagRepository catTagRepository;

    @Mock
    private MemberService memberService;

    @Mock
    private TagService tagService;

    @Mock
    private ApplicationEventPublisher eventPublisher;

    @Mock
    private EntityManager entityManager;

    @InjectMocks
    private CatService catService;

    @Nested
    @DisplayName("고양이 등록 (createCat)")
    class CreateCat {

        @Test
        @DisplayName("태그를 찾거나 만들어 붙이고 저장한다")
        void saves_with_tags() {
            Tag cheese = tag(3L, "치즈", TagType.APPEARANCE);
            when(memberService.getMember(OWNER_ID)).thenReturn(member(OWNER_ID));
            when(tagService.findOrCreateAll(List.of("#치즈"))).thenReturn(List.of(cheese));
            CatCreateRequest request = new CatCreateRequest(
                    "나비", CatType.RESCUED, null, null, null, null, null, null, List.of("#치즈"));

            CatResponse response = catService.createCat(OWNER_ID, request);

            // 서비스 안에서 만든 Cat 객체는 테스트에서 직접 꺼낼 방법이 없다.
            // save()에 넘어간 Cat을 ArgumentCaptor로 붙잡아서 태그가 제대로 붙었는지 확인한다.
            ArgumentCaptor<Cat> saved = ArgumentCaptor.forClass(Cat.class);
            verify(catRepository).save(saved.capture());
            assertThat(saved.getValue().getTags()).containsExactly(cheese);
            assertThat(response.ownerId()).isEqualTo(OWNER_ID);
            assertThat(response.tags()).extracting(TagResponse::name).containsExactly("치즈");
        }

        @Test
        @DisplayName("출생연도가 미래면 INVALID_INPUT이고 회원 조회·저장을 하지 않는다")
        void rejects_future_birth_year() {
            int nextYear = Year.now().getValue() + 1;
            CatCreateRequest request = new CatCreateRequest(
                    "미래냥", CatType.PET, null, null, nextYear, null, null, null, null);

            assertErrorCode(() -> catService.createCat(OWNER_ID, request), ErrorCode.INVALID_INPUT);
            // 검증이 맨 앞에 있어서, 잘못된 요청이면 회원 조회나 저장 쿼리를 아예 보내지 않는다.
            verifyNoInteractions(memberService, catRepository);
        }

        @Test
        @DisplayName("출생연도가 30년보다 이전이면 INVALID_INPUT")
        void rejects_too_old_birth_year() {
            // 올해 기준으로 계산해야 내년에 실행해도 테스트가 깨지지 않는다. (2026처럼 숫자를 고정하지 않는 이유)
            int tooOld = Year.now().getValue() - 31;
            CatCreateRequest request = new CatCreateRequest(
                    "할머니냥", CatType.PET, null, null, tooOld, null, null, null, null);

            assertErrorCode(() -> catService.createCat(OWNER_ID, request), ErrorCode.INVALID_INPUT);
        }
    }

    @Nested
    @DisplayName("고양이 수정 (updateCat)")
    class UpdateCat {

        private final CatUpdateRequest request =
                new CatUpdateRequest("내꺼", null, null, null, null, null, null, null, null);

        // 수정도 모든 컬럼을 다시 쓰기 때문에, 동시에 바뀐 입양 상태를 덮어쓰지 않도록 락 쿼리로 읽는다.
        // (실제 덮어쓰기 재현은 CatConcurrencyTest.update_does_not_overwrite_reservation)

        @Test
        @DisplayName("없는 고양이면 CAT_NOT_FOUND")
        void not_found() {
            when(catRepository.findByIdForUpdate(CAT_ID)).thenReturn(Optional.empty());

            assertErrorCode(() -> catService.updateCat(OWNER_ID, CAT_ID, request), ErrorCode.CAT_NOT_FOUND);
        }

        @Test
        @DisplayName("남의 고양이면 FORBIDDEN이고 이름이 바뀌지 않는다")
        void forbidden() {
            Cat cat = cat(CatType.PET, CatAdoptionStatus.NONE);
            when(catRepository.findByIdForUpdate(CAT_ID)).thenReturn(Optional.of(cat));

            assertErrorCode(() -> catService.updateCat(OTHER_ID, CAT_ID, request), ErrorCode.FORBIDDEN);
            assertThat(cat.getName()).isEqualTo("나비");
        }

        @Test
        @DisplayName("tags가 null이면 태그를 건드리지 않는다")
        void keeps_tags_when_null() {
            when(catRepository.findByIdForUpdate(CAT_ID))
                    .thenReturn(Optional.of(cat(CatType.PET, CatAdoptionStatus.NONE)));

            CatResponse response = catService.updateCat(OWNER_ID, CAT_ID, request);

            assertThat(response.name()).isEqualTo("내꺼");
            verifyNoInteractions(tagService);
        }
    }

    @Nested
    @DisplayName("입양 공고 열기·닫기 (changeAdoptionStatus)")
    class ChangeAdoptionStatus {

        @Test
        @DisplayName("공고를 열면 AVAILABLE이 되고 이벤트는 발행하지 않는다")
        void opens_without_event() {
            when(catRepository.findByIdForUpdate(CAT_ID))
                    .thenReturn(Optional.of(cat(CatType.RESCUED, CatAdoptionStatus.NONE)));

            CatResponse response = catService.changeAdoptionStatus(
                    OWNER_ID, CAT_ID, new CatAdoptionStatusRequest(CatAdoptionStatus.AVAILABLE));

            assertThat(response.adoptionStatus()).isEqualTo(CatAdoptionStatus.AVAILABLE);
            verifyNoInteractions(eventPublisher);
        }

        @Test
        @DisplayName("공고를 닫으면 NONE이 되고, 남은 신청을 거절하도록 CatAdoptionClosedEvent를 발행한다")
        void closes_with_event() {
            when(catRepository.findByIdForUpdate(CAT_ID))
                    .thenReturn(Optional.of(cat(CatType.RESCUED, CatAdoptionStatus.AVAILABLE)));

            CatResponse response = catService.changeAdoptionStatus(
                    OWNER_ID, CAT_ID, new CatAdoptionStatusRequest(CatAdoptionStatus.NONE));

            assertThat(response.adoptionStatus()).isEqualTo(CatAdoptionStatus.NONE);
            // 이벤트는 record라서 catId가 같으면 equals가 참이다. 그래서 "어떤 고양이로 발행했는지"까지 한 번에 비교된다.
            verify(eventPublisher).publishEvent(new CatAdoptionClosedEvent(CAT_ID));
        }

        @Test
        @DisplayName("RESERVED·ADOPTED를 직접 요청하면 INVALID_INPUT")
        void rejects_direct_adopted_reserved() {
            when(catRepository.findByIdForUpdate(CAT_ID))
                    .thenReturn(Optional.of(cat(CatType.RESCUED, CatAdoptionStatus.AVAILABLE)));

            assertErrorCode(() -> catService.changeAdoptionStatus(
                            OWNER_ID, CAT_ID, new CatAdoptionStatusRequest(CatAdoptionStatus.RESERVED)),
                    ErrorCode.INVALID_INPUT);

            assertErrorCode(() -> catService.changeAdoptionStatus(
                            OWNER_ID, CAT_ID, new CatAdoptionStatusRequest(CatAdoptionStatus.ADOPTED)),
                    ErrorCode.INVALID_INPUT);
        }

        @Test
        @DisplayName("남의 고양이면 FORBIDDEN이고 상태가 바뀌지 않는다")
        void forbidden() {
            Cat cat = cat(CatType.RESCUED, CatAdoptionStatus.NONE);
            when(catRepository.findByIdForUpdate(CAT_ID)).thenReturn(Optional.of(cat));

            assertErrorCode(() -> catService.changeAdoptionStatus(
                            OTHER_ID, CAT_ID, new CatAdoptionStatusRequest(CatAdoptionStatus.AVAILABLE)),
                    ErrorCode.FORBIDDEN);
            assertThat(cat.getAdoptionStatus()).isEqualTo(CatAdoptionStatus.NONE);
        }
    }

    @Nested
    @DisplayName("고양이 삭제 (deleteCat)")
    class DeleteCat {

        @Test
        @DisplayName("삭제 확인 이벤트 → 삭제 이벤트 → 실제 삭제 순서로 진행한다")
        void publishes_events_then_deletes() {
            Cat cat = cat(CatType.PET, CatAdoptionStatus.NONE);
            when(catRepository.findByIdForUpdate(CAT_ID)).thenReturn(Optional.of(cat));

            catService.deleteCat(OWNER_ID, CAT_ID);

            // 두 가짜 객체에 걸친 호출 순서를 확인한다.
            // 1. 삭제 확인(adoption이 막을 기회)
            // 2. 삭제 확정(post가 글의 cat을 비움)
            // 3. 실제 삭제
            // 3이 1보다 먼저면 리스너가 막아도 이미 삭제 요청이 들어간 뒤가 된다.
            InOrder order = inOrder(eventPublisher, catRepository);
            order.verify(eventPublisher).publishEvent(new CatDeletionRequestedEvent(CAT_ID));
            order.verify(eventPublisher).publishEvent(new CatDeletedEvent(CAT_ID));
            order.verify(catRepository).delete(cat);
        }

        @Test
        @DisplayName("리스너가 예외를 던지면(신청 이력 있음) 삭제하지 않는다")
        void does_not_delete_when_listener_blocks() {
            Cat cat = cat(CatType.PET, CatAdoptionStatus.NONE);
            when(catRepository.findByIdForUpdate(CAT_ID)).thenReturn(Optional.of(cat));

            // 신청 이력이 있으면 adoption 리스너가 예외를 던진다.
            // 리스너는 publishEvent() 안에서 실행되므로, "publishEvent가 예외를 던진다"로 흉내 낼 수 있다.
            // publishEvent는 반환값이 없는(void) 메서드라 when(...).thenThrow(...) 대신 doThrow(...).when(...) 형태를 쓴다.
            doThrow(new BusinessException(ErrorCode.INVALID_ADOPTION_STATUS))
                    .when(eventPublisher).publishEvent(new CatDeletionRequestedEvent(CAT_ID));

            assertErrorCode(() -> catService.deleteCat(OWNER_ID, CAT_ID), ErrorCode.INVALID_ADOPTION_STATUS);

            verify(eventPublisher, never()).publishEvent(new CatDeletedEvent(CAT_ID));
            verify(catRepository, never()).delete(any(Cat.class));
        }

        @Test
        @DisplayName("남의 고양이면 FORBIDDEN이고 이벤트 발행·삭제를 하지 않는다")
        void forbidden() {
            when(catRepository.findByIdForUpdate(CAT_ID))
                    .thenReturn(Optional.of(cat(CatType.PET, CatAdoptionStatus.NONE)));

            assertErrorCode(() -> catService.deleteCat(OTHER_ID, CAT_ID), ErrorCode.FORBIDDEN);

            verifyNoInteractions(eventPublisher);
            verify(catRepository, never()).delete(any(Cat.class));
        }

        @Test
        @DisplayName("없는 고양이면 CAT_NOT_FOUND")
        void not_found() {
            when(catRepository.findByIdForUpdate(CAT_ID)).thenReturn(Optional.empty());

            assertErrorCode(() -> catService.deleteCat(OWNER_ID, CAT_ID), ErrorCode.CAT_NOT_FOUND);
        }
    }

    @Nested
    @DisplayName("adoption용 상태 변경 (markReserved, markAvailable, markAdopted)")
    class MarkStatus {

        @Test
        @DisplayName("고양이를 읽은 뒤 refresh에 락을 걸어 최신 상태로 다시 읽고 RESERVED로 바꾼다")
        void reserves_after_locking_refresh() {
            Cat cat = cat(CatType.RESCUED, CatAdoptionStatus.AVAILABLE);
            when(catRepository.findById(CAT_ID)).thenReturn(Optional.of(cat));

            catService.markReserved(CAT_ID);

            // refresh에 락을 함께 걸어야 SELECT ... FOR UPDATE로 최신 커밋 값을 읽는다.
            // (락 쿼리 후 일반 refresh는 Hibernate가 FOR UPDATE를 빼서 MySQL에서 낡은 스냅샷을 읽는다)
            InOrder order = inOrder(catRepository, entityManager);
            order.verify(catRepository).findById(CAT_ID);
            order.verify(entityManager).refresh(cat, LockModeType.PESSIMISTIC_WRITE);
            assertThat(cat.getAdoptionStatus()).isEqualTo(CatAdoptionStatus.RESERVED);
        }

        @Test
        @DisplayName("이미 RESERVED인 고양이를 다시 승인하면 INVALID_ADOPTION_STATUS")
        void cannot_reserve_twice() {
            when(catRepository.findById(CAT_ID))
                    .thenReturn(Optional.of(cat(CatType.RESCUED, CatAdoptionStatus.RESERVED)));

            assertErrorCode(() -> catService.markReserved(CAT_ID), ErrorCode.INVALID_ADOPTION_STATUS);
        }

        @Test
        @DisplayName("승인 철회·취소: RESERVED → AVAILABLE")
        void releases() {
            Cat cat = cat(CatType.RESCUED, CatAdoptionStatus.RESERVED);
            when(catRepository.findById(CAT_ID)).thenReturn(Optional.of(cat));

            catService.markAvailable(CAT_ID);

            assertThat(cat.getAdoptionStatus()).isEqualTo(CatAdoptionStatus.AVAILABLE);
        }

        @Test
        @DisplayName("입양 완료: RESERVED → ADOPTED")
        void adopts() {
            Cat cat = cat(CatType.RESCUED, CatAdoptionStatus.RESERVED);
            when(catRepository.findById(CAT_ID)).thenReturn(Optional.of(cat));

            catService.markAdopted(CAT_ID);

            assertThat(cat.getAdoptionStatus()).isEqualTo(CatAdoptionStatus.ADOPTED);
        }

        @Test
        @DisplayName("없는 고양이면 CAT_NOT_FOUND이고 refresh하지 않는다")
        void not_found() {
            when(catRepository.findById(CAT_ID)).thenReturn(Optional.empty());

            assertErrorCode(() -> catService.markReserved(CAT_ID), ErrorCode.CAT_NOT_FOUND);
            verify(entityManager, never()).refresh(any(), any(LockModeType.class));
        }
    }

    @Nested
    @DisplayName("여러 고양이 태그 일괄 조회 (getTagsByCatIds)")
    class GetTagsByCatIds {

        @Test
        @DisplayName("고양이별로 태그를 묶고, 태그가 없는 고양이도 빈 목록으로 넣는다")
        void groups_by_cat_and_includes_cats_without_tags() {
            Cat nabi = cat(CatType.RESCUED, CatAdoptionStatus.AVAILABLE);
            Tag friendly = tag(7L, "개냥이", TagType.PERSONALITY);

            // CatTag.of()는 cat.entity 패키지 안에서만 쓸 수 있어서(package-private) 이 테스트에서 직접 만들 수 없다.
            // 대신 CatTag 자체를 가짜로 만들어 getCat(), getTag()가 돌려줄 값만 정한다.
            CatTag catTag = mock(CatTag.class);
            when(catTag.getCat()).thenReturn(nabi);
            when(catTag.getTag()).thenReturn(friendly);
            when(catTagRepository.findAllWithTagByCatIdIn(List.of(CAT_ID, 20L))).thenReturn(List.of(catTag));

            Map<Long, List<TagResponse>> result = catService.getTagsByCatIds(List.of(CAT_ID, 20L));

            assertThat(result.get(CAT_ID)).containsExactly(new TagResponse(7L, "개냥이", TagType.PERSONALITY));

            // 태그가 없는 고양이도 null이 아니라 빈 목록이어야, 사용하는 쪽(adoption)이 null 확인 없이 쓸 수 있다.
            assertThat(result.get(20L)).isEmpty();
        }

        @Test
        @DisplayName("빈 목록이면 조회하지 않고 빈 Map을 돌려준다")
        void returns_empty_without_query() {
            assertThat(catService.getTagsByCatIds(List.of())).isEmpty();
            verify(catTagRepository, times(0)).findAllWithTagByCatIdIn(any());
        }
    }

    /*
     * [추천 성능 개선 테스트]
     * 점수 계산과 정렬은 CatRepository의 네이티브 SQL이 하므로, 이 단위 테스트에서는
     * 서비스가 repository에 무엇을 넘기는지 와 돌려받은 행을 어떻게 바꾸는지 만 검증한다.
     * when(...)에 정확한 인자를 적어 두면, 다른 인자로 호출됐을 때 strict stubs 때문에 테스트가 실패한다.
     * 그래서 when 자체가 이 인자로 호출해야 한다 는 검증 역할도 한다.
     */
    @Nested
    @DisplayName("추천 후보 (getTopRecommendationCandidates, getRecentAvailableCats)")
    class RecommendationCandidates {

        private final LocalDateTime createdAt = LocalDateTime.of(2026, 12, 1, 10, 0);

        @Test
        @DisplayName("네이티브 쿼리 결과 행을 ScoredCatCandidate로 바꾸고, 가중치 3x2를 넘긴다")
        void converts_rows() {
            // 네이티브 쿼리는 드라이버에 따라 BIGINT가 BigInteger, SUM이 BigDecimal, DATETIME이 Timestamp로 올 수 있다.
            // 실제 MySQL과 비슷한 타입을 일부러 섞어 넣어, 서비스의 변환 코드가 어떤 타입이 와도 버티는지 확인한다.
            Object[] row = {BigInteger.valueOf(12), "나비", Timestamp.valueOf(createdAt), BigDecimal.valueOf(6)};
            when(catRepository.findTopScoredCandidates(
                    OTHER_ID, List.of(7L, 8L), List.of(1L), 3, 2, List.of(5L), 50000, 10))
                    .thenReturn(List.<Object[]>of(row));

            List<ScoredCatCandidate> result = catService.getTopRecommendationCandidates(
                    OTHER_ID, List.of(7L, 8L), List.of(1L), List.of(5L), CatService.DEFAULT_CANDIDATE_POOL_SIZE, 10);

            assertThat(result).containsExactly(new ScoredCatCandidate(12L, "나비", createdAt, 6));
        }

        @Test
        @DisplayName("빈 태그·제외 목록은 [-1]로 바꿔 넘긴다 (SQL의 IN ()은 문법 오류라서)")
        void replaces_empty_lists() {
            when(catRepository.findTopScoredCandidates(
                    OTHER_ID, List.of(-1L), List.of(1L), 3, 2, List.of(-1L), 50000, 10))
                    .thenReturn(List.of());

            // 성격 태그 없음, 제외할 고양이 없음(null)
            List<ScoredCatCandidate> result = catService.getTopRecommendationCandidates(
                    OTHER_ID, List.of(), List.of(1L), null, CatService.DEFAULT_CANDIDATE_POOL_SIZE, 10);

            // 위의 when이 정확히 [-1]로 호출될 때만 대답하므로, 결과가 나왔다는 것 자체가 변환됐다는 증거다.
            // (다른 인자로 호출됐다면 strict stubs 때문에 테스트가 실패한다)
            assertThat(result).isEmpty();
        }

        @Test
        @DisplayName("size나 후보 풀 크기가 0 이하면 쿼리를 보내지 않고 빈 목록을 돌려준다")
        void returns_empty_without_query_when_size_is_zero() {
            assertThat(catService.getTopRecommendationCandidates(
                    OTHER_ID, List.of(7L), List.of(), List.of(), CatService.DEFAULT_CANDIDATE_POOL_SIZE, 0)).isEmpty();
            assertThat(catService.getTopRecommendationCandidates(
                    OTHER_ID, List.of(7L), List.of(), List.of(), 0, 10)).isEmpty();
            assertThat(catService.getRecentAvailableCats(OTHER_ID, List.of(), 0)).isEmpty();

            verify(catRepository, never()).findTopScoredCandidates(
                    anyLong(), any(), any(), anyInt(), anyInt(), any(), anyInt(), anyInt());
            verify(catRepository, never()).findRecentAvailable(anyLong(), any(), any());
        }

        @Test
        @DisplayName("선호 태그가 없는 회원은 최근 등록순 size마리를 첫 페이지로 가져온다")
        void recent_available_uses_first_page() {
            Cat cat = cat(CatType.RESCUED, CatAdoptionStatus.AVAILABLE);

            // PageRequest.of(0, size): 0번째 페이지에서 size개 = SQL의 LIMIT size
            when(catRepository.findRecentAvailable(OTHER_ID, List.of(-1L), PageRequest.of(0, 10)))
                    .thenReturn(List.of(cat));

            assertThat(catService.getRecentAvailableCats(OTHER_ID, List.of(), 10)).containsExactly(cat);
        }

        @Test
        @DisplayName("이미 신청한 고양이 목록이 있으면 그대로 제외 조건으로 넘긴다")
        void passes_excluded_cat_ids() {
            when(catRepository.findRecentAvailable(OTHER_ID, List.of(5L, 6L), PageRequest.of(0, 3)))
                    .thenReturn(List.of());

            // [-1]로 바뀌지 않고 [5, 6]이 그대로 넘어가야 위의 when과 맞아떨어진다
            assertThat(catService.getRecentAvailableCats(OTHER_ID, List.of(5L, 6L), 3)).isEmpty();
        }
    }

    // - 메서드 -

    private static Member member(Long id) {
        Member member = new Member("tester" + id, "pw", "닉네임" + id);
        ReflectionTestUtils.setField(member, "id", id);
        return member;
    }

    /**
     * 회원 2가 등록한 고양이를 원하는 입양 상태로 만든다.
     * 서비스는 cat.getId()로 이벤트를 발행하고 응답을 만들기 때문에, DB가 채워 줄 id를 직접 넣어 둔다.
     */
    private static Cat cat(CatType type, CatAdoptionStatus status) {
        Cat cat = Cat.builder().member(member(OWNER_ID)).name("나비").type(type).build();
        ReflectionTestUtils.setField(cat, "id", CAT_ID);
        ReflectionTestUtils.setField(cat, "adoptionStatus", status);
        return cat;
    }

    private static Tag tag(Long id, String name, TagType type) {
        Tag tag = Tag.createFree(name);
        ReflectionTestUtils.setField(tag, "id", id);
        ReflectionTestUtils.setField(tag, "type", type);
        return tag;
    }

    private static void assertErrorCode(ThrowingCallable call, ErrorCode expected) {
        assertThatThrownBy(call)
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(expected);
    }
}