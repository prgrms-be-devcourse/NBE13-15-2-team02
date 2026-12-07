package com.team02.catservice.tag.service;

import com.team02.catservice.global.exception.BusinessException;
import com.team02.catservice.global.exception.ErrorCode;
import com.team02.catservice.tag.entity.Tag;
import com.team02.catservice.tag.entity.TagType;
import com.team02.catservice.tag.repository.TagRepository;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * TagService 단위 테스트
 * <p>
 * [스프링 없이 Mockito로 테스트 하는 방식]
 * - @ExtendWith(MockitoExtension.class): Junit이 테스트마다 @Mock, @InjectMocks를 새로 만들어 준다.
 * - @Mock TagRepository: 진짜 DB 대신 "시킨 대로만 대답하는 가짜". when(...).thenReturn(...)으로 대답을 정한다.
 * - @InjectMocks TagService: 진짜 TagService를 만들면서 생성자에 위의 가짜 repository를 넣어 준다.
 * 그래서 서버나 DB 없이, TagService의 로직(정규화, 중복 제거, 개수 검사)만 빠르게 검증할 수 있다.
 * <p>
 * [Mockito strict stubs]
 * MockitoExtension은 기본으로 엄격 모드라서, when(...)으로 정해 둔 대답을 테스트에서 한 번도 쓰지 않으면
 * "UnnecessaryStubbingException"으로 테스트가 실패한다. 필요한 대답만 정해 두는 습관을 들이기 위한 장치다.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("태그 서비스")
public class TagServiceTest {

    @Mock
    private TagRepository tagRepository;

    @InjectMocks
    private TagService tagService;

    @Nested
    @DisplayName("태그 이름 정규화 (normalize)")
    class Normalize {

        /*
         * [@ParameterizedTest + @CsvSource]
         * 한 줄이 테스트 한 번이다. "입력, 기대값" 쌍을 쉼표로 나눠 normalizes(raw, expected)에 넣는다.
         * 입력을 작은따옴표('')로 감싼 이유: CSV는 값 앞뒤 공백을 자동으로 지우는데,
         * 따옴표로 감싸야 " #치즈 "의 공백이 그대로 전달되어 공백 처리 규칙을 검증할 수 있다.
         * \u3000은 자바 소스에서 전각 공백 문자로 바뀐다. 한글 입력기에서 들어올 수 있는 공백이다.
         */
        // 단일 테스트 여러 번 실행 할 수 있게 해주는 어노테이션
        @ParameterizedTest(name = "\"{0}\" → \"{1}\"")
        @CsvSource({
                "'치즈', 치즈",
                "'#치즈', 치즈",
                "'##치즈', 치즈",
                "'  #치즈  ', 치즈",
                "'# 치즈', 치즈",
                "'#날씨 맑음', 날씨맑음",
                "'밥을 빨리먹음', 밥을빨리먹음",
                "'Cute Cat', cutecat",
                "'개\u3000냥이', 개냥이",
                "'치#즈', 치#즈"    // 맨 앞이 아닌 #은 남긴다
        })
        @DisplayName("공백 제거 → 앞의 # 제거 → 영문 소문자 순서로 정규화")
        void normalizes(String raw, String expected) {
            assertThat(tagService.normalize(raw)).isEqualTo(expected);
        }

        @ParameterizedTest(name = "\"{0}\"")
        @ValueSource(strings = {"", "   ", "#", "###", "# #"})
        @DisplayName("정규화한 결과가 빈 문자열이면 INVALID_TAG_NAME")
        void fails_when_empty_after_normalize(String raw) {
            assertErrorCode(() -> tagService.normalize(raw), ErrorCode.INVALID_TAG_NAME);
        }

        @Test
        @DisplayName("null이면 INVALID_TAG_NAME")
        void fails_when_null() {
            assertErrorCode(() -> tagService.normalize(null), ErrorCode.INVALID_TAG_NAME);
        }

        @Test
        @DisplayName("20자는 통과하고 21자는 INVALID_TAG_NAME")
        void length_boundary() {
            assertThat(tagService.normalize("가".repeat(20))).hasSize(20);
            assertErrorCode(() -> tagService.normalize("가".repeat(21)), ErrorCode.INVALID_TAG_NAME);
        }

        // 경계값 테스트: 규칙이 "1~20자"라면 20자(통과)와 21자(실패)를 둘 다 확인해야
        // 조건식의 < 와 <= 실수를 잡을 수 있다.
        @Test
        @DisplayName("길이는 정규화한 뒤에 센다 (#과 공백은 길이에 포함되지 않는다)")
        void length_is_counted_after_normalize() {
            String raw = "#" + "가".repeat(10) + " " + "가".repeat(10);

            assertThat(tagService.normalize(raw)).hasSize(20);
        }
    }

        @Nested
        @DisplayName("태그 찾기·만들기 (findOrCreateAll)")
        class FindOrCreateAll {

            @Test
            @DisplayName("null이나 빈 목록이면 DB를 조회하지 않고 빈 목록을 돌려준다")
            void returns_empty_without_query() {
                assertThat(tagService.findOrCreateAll(null)).isEmpty();
                assertThat(tagService.findOrCreateAll(List.of())).isEmpty();

                // verifyNoInteractions: 가짜 repository의 어떤 메서드도 호출되지 않았는지 확인한다.
                // "필요 없을 때는 DB 쿼리를 보내지 않는다"는 동작을 검증하는 방법이다."
                verifyNoInteractions(tagRepository);
            }

            @Test
            @DisplayName("있는 태그는 재사용하고, 없는 이름만 FREE 태그로 저장한다")
            void reuses_existing_and_create_missing() {
                Tag cheese = tag(3L, "치즈", TagType.APPEARANCE);

                // 정규화된 이름 목록이 "정확히" 이 값으로 들어와야 cheese를 돌려준다.
                // 즉 "#치즈"가 "치즈"로, "밥을 빨리먹음"이 "밥을빨리먹음"으로 바뀌어 조회되는지도 함께 검증한다.
                when(tagRepository.findAllByNameIn(List.of("치즈", "밥을빨리먹음")))
                        .thenReturn(List.of(cheese));

                // thenAnswer: 고정값 대신 "호출될 때 받은 인자"로 대답을 만든다.
                // getArgument(0)은 save()에 넘어온 Tag를 그대로 돌려준다는 뜻으로, 진짜 save()의 동작을 흉내 낸다.
                when(tagRepository.save(any(Tag.class)))
                        .thenAnswer(call -> call.getArgument(0));

                List<Tag> result = tagService.findOrCreateAll(List.of("#치즈", "밥을 빨리먹음"));

                assertThat(result).extracting(Tag::getName).containsExactly("치즈", "밥을빨리먹음");

                // isSameAs: 값이 같은지가 아니라 "같은 객체"인지 확인한다. 기존 태그를 새로 만들지 않고 재사용했다는 증거다.
                assertThat(result.get(0)).isSameAs(cheese);
                assertThat(result.get(1).getType()).isEqualTo(TagType.FREE);

                // 저장은 없는 이름 1개에 대해서만, 딱 1번 일어나야 한다. (FREE 태그)
                verify(tagRepository, times(1)).save(any(Tag.class));
            }

            @Test
            @DisplayName("정규화 후 같은 이름은 하나로 합친다")
            void merges_duplicates_after_normalize() {
                Tag cheese = tag(3L, "치즈", TagType.APPEARANCE);
                when(tagRepository.findAllByNameIn(List.of("치즈"))).thenReturn(List.of(cheese));

                List<Tag> result = tagService.findOrCreateAll(List.of("#치즈", "치즈", " 치즈 "));

                assertThat(result).containsExactly(cheese);
            }

            @Test
            @DisplayName("서로 다른 이름이 11개면 TAG_LIMIT_EXCEEDED이고 DB를 건드리지 않는다")
            void fails_when_more_than_ten() {
                List<String> names = numberedNames(11);

                assertErrorCode(() -> tagService.findOrCreateAll(names), ErrorCode.TAG_LIMIT_EXCEEDED);
                verifyNoInteractions(tagRepository);
            }

            @Test
            @DisplayName("11개를 보내도 중복을 합쳐 10개가 되면 통과한다 (개수는 중복 제거 후에 센다)")
            void counts_after_merging_duplicates() {
                List<String> names = new ArrayList<>(numberedNames(10));
                names.add("#태그1");
                when(tagRepository.findAllByNameIn(anyCollection())).thenReturn(List.of());
                when(tagRepository.save(any(Tag.class))).thenAnswer(call -> call.getArgument(0));

                List<Tag> result = tagService.findOrCreateAll(names);

                assertThat(result).hasSize(10);
            }
        }

        @Nested
        @DisplayName("id로 태그 조회 (getTagsByIds)")
        class GetTagsByIds {

            @Test
            @DisplayName("요청한 id가 모두 있으면 돌려준다")
            void returns_all() {
                Tag cheese = tag(3L, "치즈", TagType.APPEARANCE);
                Tag friendly = tag(7L, "개냥이", TagType.PERSONALITY);
                when(tagRepository.findAllById(Set.of(3L, 7L))).thenReturn(List.of(cheese, friendly));

                assertThat(tagService.getTagsByIds(List.of(3L, 7L))).containsExactly(cheese, friendly);
            }

            @Test
            @DisplayName("없는 id가 섞여 있으면 TAG_NOT_FOUND")
            void fails_when_missing() {
                Tag cheese = tag(3L, "치즈", TagType.APPEARANCE);
                when(tagRepository.findAllById(Set.of(3L, 999L))).thenReturn(List.of(cheese));

                assertErrorCode(() -> tagService.getTagsByIds(List.of(3L, 999L)), ErrorCode.TAG_NOT_FOUND);
            }

            @Test
            @DisplayName("같은 id를 두 번 보내도 개수 불일치로 오판하지 않는다")
            void ignores_duplicate_ids() {
                Tag friendly = tag(7L, "개냥이", TagType.PERSONALITY);

                // 서비스는 [7, 7]을 LinkedHashSet으로 바꿔 [7]만 조회한다.
                // Mockito는 인자를 equals로 비교하고, Set끼리는 원소가 같으면 equals가 참이라 Set.of(7L)과 맞아떨어진다.
                when(tagRepository.findAllById(Set.of(7L))).thenReturn(List.of(friendly));

                assertThat(tagService.getTagsByIds(List.of(7L, 7L))).containsExactly(friendly);
            }
        }

        // - 메서드 -

        /**
         * 테스트용 태그
         * <p>
         * 실제로는 id를 DB가, 프리셋 종류를 data.sql이 정하지만 테스트에는 DB가 없고 Tag에 프리셋을 만드는 생성자도 없어서,
         * createFree로 만든 뒤 ReflectionTestUtils로 private 필드(id는 BaseEntity의 필드)를 직접 채운다.
         */
        private static Tag tag(Long id, String name, TagType type) {
            Tag tag = Tag.createFree(name);
            ReflectionTestUtils.setField(tag, "id", id);
            ReflectionTestUtils.setField(tag, "type", type);
            return tag;
        }

        private static List<String> numberedNames(int count) {
            List<String> names = new ArrayList<>();
            for (int i = 1; i <= count; i++) {
                names.add("태그" + i);
            }
            return names;
        }

        /**
         * 이 코드를 실행하면 BusinessException이 나고, 그 에러 코드가 expected다 를 한 줄로 확인한다.
         * <p>
         * 예외 종류만 보면 어떤 규칙에 걸렸는지 구분할 수 없어서 에로 코드까지 비교한다.
         */
        private static void assertErrorCode(ThrowingCallable call, ErrorCode expected) {
            assertThatThrownBy(call)
                    .isInstanceOf(BusinessException.class)
                    .extracting(e -> ((BusinessException) e).getErrorCode())
                    .isEqualTo(expected);
        }
}
