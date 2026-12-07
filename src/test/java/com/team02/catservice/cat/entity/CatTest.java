package com.team02.catservice.cat.entity;

import com.team02.catservice.global.exception.BusinessException;
import com.team02.catservice.global.exception.ErrorCode;
import com.team02.catservice.member.entity.Member;
import com.team02.catservice.tag.entity.Tag;
import com.team02.catservice.tag.entity.TagType;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Year;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Cat 엔티티 단위 테스트
 * 입양 상태 전이와 태그 교체 규칙은 엔티티 메서드 안에 있으므로, Mockito도 스프링도 없이
 * 순수 자바 객체로 만들어 메서드를 호출하고 결과를 확인한다. 가장 빠르고 가장 중요한 테스트다.
 */
@DisplayName("고양이 엔티티")
class CatTest {

    private static final Long OWNER_ID = 2L;

    @Nested
    @DisplayName("생성")
    class Create {

        @Test
        @DisplayName("품종·성별·중성화를 생략하면 UNKNOWN, 입양 상태는 NONE으로 시작한다")
        void defaults() {
            Cat cat = Cat.builder().member(owner()).name("까미").type(CatType.STRAY).build();

            assertThat(cat.getBreed()).isEqualTo(Breed.UNKNOWN);
            assertThat(cat.getGender()).isEqualTo(Gender.UNKNOWN);
            assertThat(cat.getNeutered()).isEqualTo(Neutered.UNKNOWN);
            assertThat(cat.getAdoptionStatus()).isEqualTo(CatAdoptionStatus.NONE);
            assertThat(cat.getTags()).isEmpty();
        }

        @Test
        @DisplayName("나이는 올해 기준으로 계산하고, 출생연도를 모르면 null")
        void age() {
            int twoYearsAgo = Year.now().getValue() - 2;

            assertThat(cat(CatType.PET, twoYearsAgo).getAge()).isEqualTo(2);
            assertThat(cat(CatType.PET, null).getAge()).isNull();
        }

        @Test
        @DisplayName("등록자 본인인지 확인한다")
        void is_owned_by() {
            Cat cat = cat(CatType.PET);

            assertThat(cat.isOwnedBy(OWNER_ID)).isTrue();
            assertThat(cat.isOwnedBy(1L)).isFalse();
        }
    }

    @Nested
    @DisplayName("정보 수정 (update)")
    class Update {

        @Test
        @DisplayName("null인 값은 바꾸지 않고, 보낸 값만 바꾼다")
        void changes_only_non_null() {
            Cat cat = Cat.builder().member(owner()).name("나비").type(CatType.RESCUED)
                    .breed(Breed.KOREAN_SHORTHAIR).description("구조했어요").build();

            cat.update(null, null, null, null, null, Neutered.YES, "중성화했어요", null);

            assertThat(cat.getName()).isEqualTo("나비");
            assertThat(cat.getBreed()).isEqualTo(Breed.KOREAN_SHORTHAIR);
            assertThat(cat.getNeutered()).isEqualTo(Neutered.YES);
            assertThat(cat.getDescription()).isEqualTo("중성화했어요");
        }

        @Test
        @DisplayName("공고가 닫혀 있으면 길고양이로 바꿀 수 있다")
        void can_change_to_stray_when_none() {
            Cat cat = cat(CatType.RESCUED);

            cat.update(null, CatType.STRAY, null, null, null, null, null, null);

            assertThat(cat.getType()).isEqualTo(CatType.STRAY);
        }

        /*
         * [@EnumSource]
         * enum 값 중 names에 적은 것들로 테스트를 한 번씩 실행한다. 여기서는 3번 실행된다.
         * "NONE이 아닌 모든 상태에서 실패해야 한다" 같은 규칙을 빠짐없이 확인할 때 쓴다.
         */
        @ParameterizedTest
        @EnumSource(value = CatAdoptionStatus.class, names = {"AVAILABLE", "RESERVED", "ADOPTED"})
        @DisplayName("공고가 열린 뒤에는 길고양이로 바꿀 수 없다 (INVALID_ADOPTION_STATUS)")
        void cannot_change_to_stray_after_open(CatAdoptionStatus status) {
            Cat cat = withStatus(cat(CatType.RESCUED), status);

            assertErrorCode(() -> cat.update(null, CatType.STRAY, null, null, null, null, null, null),
                    ErrorCode.INVALID_ADOPTION_STATUS);
            assertThat(cat.getType()).isEqualTo(CatType.RESCUED);
        }
    }

    @Nested
    @DisplayName("입양 공고 열기·닫기")
    class OpenAndClose {

        @Test
        @DisplayName("구조묘는 NONE에서 AVAILABLE로 공고를 연다")
        void opens() {
            Cat cat = cat(CatType.RESCUED);

            cat.openAdoption();

            assertThat(cat.getAdoptionStatus()).isEqualTo(CatAdoptionStatus.AVAILABLE);
        }

        @Test
        @DisplayName("길고양이는 공고를 열 수 없다 (INVALID_ADOPTION_STATUS)")
        void stray_cannot_open() {
            Cat cat = cat(CatType.STRAY);

            // cat::openAdoption은 "cat.openAdoption()을 실행하라"는 메서드 참조다. 예외 검증 도우미에 넘기기 위해 쓴다.
            assertErrorCode(cat::openAdoption, ErrorCode.INVALID_ADOPTION_STATUS);
            // 예외가 났을 때 상태가 바뀌지 않았는지도 확인한다. 검사보다 대입이 먼저면 이 줄에서 잡힌다.
            assertThat(cat.getAdoptionStatus()).isEqualTo(CatAdoptionStatus.NONE);
        }

        @ParameterizedTest
        @EnumSource(value = CatAdoptionStatus.class, names = {"AVAILABLE", "RESERVED", "ADOPTED"})
        @DisplayName("NONE이 아니면 공고를 열 수 없다")
        void cannot_open_when_not_none(CatAdoptionStatus status) {
            Cat cat = withStatus(cat(CatType.RESCUED), status);

            assertErrorCode(cat::openAdoption, ErrorCode.INVALID_ADOPTION_STATUS);
            assertThat(cat.getAdoptionStatus()).isEqualTo(status);
        }

        @Test
        @DisplayName("AVAILABLE에서 NONE으로 공고를 닫는다")
        void closes() {
            Cat cat = withStatus(cat(CatType.RESCUED), CatAdoptionStatus.AVAILABLE);

            cat.closeAdoption();

            assertThat(cat.getAdoptionStatus()).isEqualTo(CatAdoptionStatus.NONE);
        }

        @ParameterizedTest
        @EnumSource(value = CatAdoptionStatus.class, names = {"NONE", "RESERVED", "ADOPTED"})
        // "RESERVED 상태에서는 공고를 닫을 수 없다". 입양 진행 중에 공고가 닫히는 것을 막는 핵심 규칙이다.
        @DisplayName("AVAILABLE이 아니면 공고를 닫을 수 없다 (입양 진행 중인 RESERVED 포함)")
        void cannot_close_when_not_available(CatAdoptionStatus status) {
            Cat cat = withStatus(cat(CatType.RESCUED), status);

            assertErrorCode(cat::closeAdoption, ErrorCode.INVALID_ADOPTION_STATUS);
        }
    }

    @Nested
    @DisplayName("입양 진행에 따른 상태 변경")
    class AdoptionProgress {

        @Test
        @DisplayName("승인(AVAILABLE → RESERVED) → 완료(RESERVED → ADOPTED)")
        void reserve_then_complete() {
            Cat cat = withStatus(cat(CatType.RESCUED), CatAdoptionStatus.AVAILABLE);

            cat.reserve();
            assertThat(cat.getAdoptionStatus()).isEqualTo(CatAdoptionStatus.RESERVED);

            cat.completeAdoption();
            assertThat(cat.getAdoptionStatus()).isEqualTo(CatAdoptionStatus.ADOPTED);
        }

        @Test
        @DisplayName("승인 후 거절·취소하면 RESERVED → AVAILABLE로 돌아간다")
        void release() {
            Cat cat = withStatus(cat(CatType.RESCUED), CatAdoptionStatus.RESERVED);

            cat.release();

            assertThat(cat.getAdoptionStatus()).isEqualTo(CatAdoptionStatus.AVAILABLE);
        }

        @Test
        // "고양이 하나에 APPROVED는 1건". 두 번째 승인이 RESERVED 상태에서 막히는 것이 이 규칙의 근거다.
        @DisplayName("이미 RESERVED면 다시 승인할 수 없다 (고양이 하나에 승인 1건)")
        void cannot_reserve_twice() {
            Cat cat = withStatus(cat(CatType.RESCUED), CatAdoptionStatus.RESERVED);

            assertErrorCode(cat::reserve, ErrorCode.INVALID_ADOPTION_STATUS);
        }

        @ParameterizedTest
        @EnumSource(value = CatAdoptionStatus.class, names = {"NONE", "AVAILABLE", "ADOPTED"})
        @DisplayName("RESERVED가 아니면 입양 완료, 입양 신청 승인 철회·취소를 할 수 없다")
        void cannot_complete_or_release_when_not_reserved(CatAdoptionStatus status) {
            Cat cat = withStatus(cat(CatType.RESCUED), status);

            assertErrorCode(cat::completeAdoption, ErrorCode.INVALID_ADOPTION_STATUS);
            assertErrorCode(cat::release, ErrorCode.INVALID_ADOPTION_STATUS);
        }
    }

    @Nested
    @DisplayName("태그 전체 교체 (replaceTags)")
    class ReplaceTags {

        // @Nested 클래스의 필드는 테스트마다 새로 만들어진다. 테스트끼리 태그 객체를 공유해도 서로 영향이 없다.
        private final Tag cheese = tag(3L, "치즈", TagType.APPEARANCE);
        private final Tag friendly = tag(7L, "개냥이", TagType.PERSONALITY);
        private final Tag calm = tag(8L, "얌전함", TagType.PERSONALITY);

        @Test
        @DisplayName("태그를 순서대로 붙인다")
        void adds_tags() {
            Cat cat = cat(CatType.PET);

            cat.replaceTags(List.of(cheese, friendly));

            assertThat(cat.getTags()).containsExactly(cheese, friendly);
        }

        @Test
        @DisplayName("겹치는 태그는 지우지 않고 그대로 두고, 빠진 태그만 지우고 새 태그만 더한다")
        void keeps_overlapping_tags() {
            Cat cat = cat(CatType.PET);
            cat.replaceTags(List.of(cheese, friendly));
            CatTag keptCheese = cat.getCatTags().get(0);

            cat.replaceTags(List.of(cheese, calm));

            assertThat(cat.getTags()).containsExactly(cheese, calm);
            // 같은 CatTag 객체가 남아 있어야 DELETE 후 INSERT가 일어나지 않는다 (유니크 제약 충돌 방지)
            assertThat(cat.getCatTags().get(0)).isSameAs(keptCheese);
        }

        @Test
        @DisplayName("같은 태그가 두 번 들어오면 하나만 붙인다")
        void merges_duplicates() {
            Cat cat = cat(CatType.PET);

            cat.replaceTags(List.of(cheese, cheese));

            assertThat(cat.getTags()).containsExactly(cheese);
        }

        @Test
        @DisplayName("빈 목록이면 태그를 모두 지운다")
        void clears_with_empty() {
            Cat cat = cat(CatType.PET);
            cat.replaceTags(List.of(cheese, friendly));

            cat.replaceTags(List.of());

            assertThat(cat.getTags()).isEmpty();
        }

        @Test
        @DisplayName("10개까지는 붙일 수 있다")
        void allows_ten() {
            Cat cat = cat(CatType.PET);

            cat.replaceTags(numberedTags(10));

            assertThat(cat.getTags()).hasSize(10);
        }

        @Test
        @DisplayName("11개면 TAG_LIMIT_EXCEEDED이고 기존 태그는 그대로 남는다")
        void fails_when_more_than_ten_and_keeps_existing() {
            Cat cat = cat(CatType.PET);
            cat.replaceTags(List.of(cheese));

            assertErrorCode(() -> cat.replaceTags(numberedTags(11)), ErrorCode.TAG_LIMIT_EXCEEDED);
            // replaceTags는 개수 검사를 기존 태그를 지우기 "전에" 한다. 그래서 실패해도 기존 태그가 남는다.
            assertThat(cat.getTags()).containsExactly(cheese);
        }
    }

    /*
     * [추천 성능 개선] 복합 인덱스 확인
     * 인덱스는 엔티티 메서드가 아니라 @Table 어노테이션에 적힌 설정이다.
     * 누가 실수로 지우면 기능은 그대로 동작하지만 추천 조회가 조용히 느려지므로(테이블 전체 읽기),
     * 리플렉션으로 어노테이션을 꺼내 인덱스가 남아 있는지 확인해 둔다.
     * 실제로 DB에 만들어졌는지는 로컬 MySQL에서 SHOW INDEX FROM cat; 으로 확인한다.
     */
    @Test
    @DisplayName("추천 후보 조회용 (adoption_status, created_at) 복합 인덱스가 있다")
    void has_recommendation_index() {
        Table table = Cat.class.getAnnotation(Table.class);

        assertThat(table.indexes())
                .extracting(Index::columnList)
                .anySatisfy(columns -> assertThat(columns.replace(" ", ""))
                        .isEqualTo("adoption_status,created_at"));
    }

    // - 메서드 -

    private static Member owner() {
        Member member = new Member("tester2", "pw", "테스트회원2");
        ReflectionTestUtils.setField(member, "id", OWNER_ID);
        return member;
    }

    private static Cat cat(CatType type) {
        return cat(type, null);
    }

    private static Cat cat(CatType type, Integer birthYear) {
        return Cat.builder().member(owner()).name("나비").type(type).birthYear(birthYear).build();
    }

    /**
     * 원하는 입양 상태에서 테스트를 시작하려고 필드를 직접 바꾼다.
     * 예를 들어 ADOPTED를 만들려면 열기 → 예약 → 완료를 모두 거쳐야 하는데,
     * 그러면 앞 단계가 깨졌을 때 상관없는 테스트까지 함께 실패해서 원인을 찾기 어려워진다.
     */
    private static Cat withStatus(Cat cat, CatAdoptionStatus status) {
        ReflectionTestUtils.setField(cat, "adoptionStatus", status);
        return cat;
    }

    private static Tag tag(Long id, String name, TagType type) {
        Tag tag = Tag.createFree(name);
        ReflectionTestUtils.setField(tag, "id", id);
        ReflectionTestUtils.setField(tag, "type", type);
        return tag;
    }

    private static List<Tag> numberedTags(int count) {
        List<Tag> tags = new ArrayList<>();
        for (long i = 1; i <= count; i++) {
            tags.add(tag(100 + i, "태그" + i, TagType.FREE));
        }
        return tags;
    }

    private static void assertErrorCode(ThrowingCallable call, ErrorCode expected) {
        assertThatThrownBy(call)
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(expected);
    }
}