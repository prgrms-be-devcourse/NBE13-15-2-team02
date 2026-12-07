package com.team02.catservice.tag.service;

import com.team02.catservice.global.exception.BusinessException;
import com.team02.catservice.global.exception.ErrorCode;
import com.team02.catservice.member.entity.Member;
import com.team02.catservice.member.service.MemberService;
import com.team02.catservice.tag.dto.PreferredTagRequest;
import com.team02.catservice.tag.dto.TagResponse;
import com.team02.catservice.tag.entity.MemberPreferredTag;
import com.team02.catservice.tag.entity.Tag;
import com.team02.catservice.tag.entity.TagType;
import com.team02.catservice.tag.repository.MemberPreferredTagRepository;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * PreferredTagService 단위 테스트.
 * 선호 태그 교체의 핵심은 "검증 → 벌크 삭제 → 저장" 순서다.
 * 순서가 틀리면 (1) 겹치는 태그가 유니크 제약에 걸리거나 (2) 검증 실패 전에 기존 데이터가 지워질 수 있어서,
 * 결과값뿐 아니라 "호출 순서"와 "호출되지 않음"까지 검증한다.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("선호 태그 서비스")
class PreferredTagServiceTest {

    private static final Long MEMBER_ID = 2L;

    @Mock
    private MemberPreferredTagRepository preferredTagRepository;

    @Mock
    private TagService tagService;

    @Mock
    private MemberService memberService;

    @InjectMocks
    private PreferredTagService preferredTagService;

    /*
     * [ArgumentCaptor]
     * 가짜 repository에 "무엇이 넘어갔는지" 붙잡아 두었다가 꺼내 보는 도구다.
     * saveAll()은 반환값을 쓰지 않아서 결과만으로는 무엇이 저장됐는지 알 수 없으니, 넘어간 목록을 직접 확인한다.
     * List<MemberPreferredTag>처럼 제네릭 타입은 ArgumentCaptor.forClass로 만들기 번거로워 @Captor로 선언했다.
     */
    @Captor
    private ArgumentCaptor<List<MemberPreferredTag>> savedCaptor;

    @Nested
    @DisplayName("선호 태그 만들기 (MemberPreferredTag.of)")
    class Create {

        @Test
        @DisplayName("외모·성격 프리셋 태그는 선호 태그가 될 수 있다")
        void allows_preset() {
            Member member = member(MEMBER_ID);

            assertThat(MemberPreferredTag.of(member, tag(1L, "장모", TagType.APPEARANCE)).getTag().getName())
                    .isEqualTo("장모");
            assertThat(MemberPreferredTag.of(member, tag(7L, "개냥이", TagType.PERSONALITY)).getTag().getName())
                    .isEqualTo("개냥이");
        }

        @Test
        @DisplayName("자유(FREE) 태그는 선호 태그가 될 수 없다 INVALID_TAG")
        void rejects_free() {
            Member member = member(MEMBER_ID);
            Tag free = tag(20L, "밥을빨리먹음", TagType.FREE);

            assertErrorCode(() -> MemberPreferredTag.of(member, free), ErrorCode.INVALID_TAG);
        }
    }

    @Nested
    @DisplayName("선호 태그 전체 교체 (replacePreferredTags)")
    class Replace {

        @Test
        @DisplayName("기존 선호 태그를 지운 뒤 새 태그를 저장하고, 저장된 목록을 돌려준다")
        void deletes_then_saves() {
            Member member = member(MEMBER_ID);
            Tag friendly = tag(7L, "개냥이", TagType.PERSONALITY);
            Tag longHair = tag(1L, "장모", TagType.APPEARANCE);
            when(memberService.getMember(MEMBER_ID)).thenReturn(member);
            when(tagService.getTagsByIds(List.of(7L, 1L))).thenReturn(List.of(friendly, longHair));
            when(preferredTagRepository.findAllWithTagByMemberId(MEMBER_ID)).thenReturn(List.of(
                    MemberPreferredTag.of(member, longHair),
                    MemberPreferredTag.of(member, friendly)));

            List<TagResponse> result = preferredTagService.replacePreferredTags(
                    MEMBER_ID, new PreferredTagRequest(List.of(7L, 1L)));

            // [InOrder] 일반 verify는 "호출됐는지"만 보지만, InOrder는 "이 순서로 호출됐는지"까지 본다.
            // 벌크 삭제가 저장보다 먼저여야 겹치는 태그가 유니크 제약에 걸리지 않는다.
            InOrder order = inOrder(preferredTagRepository);
            order.verify(preferredTagRepository).deleteAllByMemberId(MEMBER_ID);
            order.verify(preferredTagRepository).saveAll(savedCaptor.capture());

            assertThat(savedCaptor.getValue()).extracting(saved -> saved.getTag().getName())
                    .containsExactly("개냥이", "장모");

            // 응답은 저장한 목록이 아니라 다시 조회한 결과다(외모 → 성격 순으로 정렬된 조회 쿼리).
            // 그래서 요청 순서(개냥이, 장모)와 응답 순서(장모, 개냥이)가 다르다.
            assertThat(result).extracting(TagResponse::name).containsExactly("장모", "개냥이");
        }

        @Test
        @DisplayName("자유 태그가 섞여 있으면 INVALID_TAG이고, 기존 선호 태그는 지우지 않는다")
        void does_not_delete_when_free_tag_included() {
            Member member = member(MEMBER_ID);
            Tag friendly = tag(7L, "개냥이", TagType.PERSONALITY);
            Tag free = tag(20L, "밥을빨리먹음", TagType.FREE);
            when(memberService.getMember(MEMBER_ID)).thenReturn(member);
            when(tagService.getTagsByIds(List.of(7L, 20L))).thenReturn(List.of(friendly, free));

            assertErrorCode(() -> preferredTagService.replacePreferredTags(
                    MEMBER_ID, new PreferredTagRequest(List.of(7L, 20L))), ErrorCode.INVALID_TAG);

            // never(): 한 번도 호출되지 않았는지 확인한다.
            // 검증(프리셋 확인)을 삭제보다 먼저 하기 때문에, 실패해도 기존 선호 태그는 그대로 남는다.
            verify(preferredTagRepository, never()).deleteAllByMemberId(any());
            verify(preferredTagRepository, never()).saveAll(anyList());
        }

        @Test
        @DisplayName("없는 태그 id가 있으면 TAG_NOT_FOUND이고, 기존 선호 태그는 지우지 않는다")
        void does_not_delete_when_tag_missing() {
            when(memberService.getMember(MEMBER_ID)).thenReturn(member(MEMBER_ID));

            // thenThrow: TagService가 "없는 태그" 예외를 던지는 상황을 흉내 낸다.
            // TagService 자체는 TagServiceTest에서 따로 검증한다.
            when(tagService.getTagsByIds(List.of(999L)))
                    .thenThrow(new BusinessException(ErrorCode.TAG_NOT_FOUND));

            assertErrorCode(() -> preferredTagService.replacePreferredTags(
                    MEMBER_ID, new PreferredTagRequest(List.of(999L))), ErrorCode.TAG_NOT_FOUND);

            verify(preferredTagRepository, never()).deleteAllByMemberId(any());
        }

        @Test
        @DisplayName("빈 배열이면 기존 선호 태그를 모두 지우고 빈 목록을 돌려준다")
        void clears_all_with_empty_list() {
            when(memberService.getMember(MEMBER_ID)).thenReturn(member(MEMBER_ID));
            when(tagService.getTagsByIds(List.of())).thenReturn(List.of());
            when(preferredTagRepository.findAllWithTagByMemberId(MEMBER_ID)).thenReturn(List.of());

            List<TagResponse> result = preferredTagService.replacePreferredTags(
                    MEMBER_ID, new PreferredTagRequest(List.of()));

            verify(preferredTagRepository).deleteAllByMemberId(MEMBER_ID);
            assertThat(result).isEmpty();
        }
    }

    @Test
    @DisplayName("선호 태그 조회 (getPreferredTags): 이름과 종류를 담은 TagResponse로 돌려준다")
    void get_preferred_tags() {
        Member member = member(MEMBER_ID);
        when(preferredTagRepository.findAllWithTagByMemberId(MEMBER_ID)).thenReturn(List.of(
                MemberPreferredTag.of(member, tag(1L, "장모", TagType.APPEARANCE)),
                MemberPreferredTag.of(member, tag(7L, "개냥이", TagType.PERSONALITY))));

        List<TagResponse> result = preferredTagService.getPreferredTags(MEMBER_ID);

        assertThat(result).containsExactly(
                new TagResponse(1L, "장모", TagType.APPEARANCE),
                new TagResponse(7L, "개냥이", TagType.PERSONALITY));
    }

    // - 메서드 -

    private static Member member(Long id) {
        Member member = new Member("tester" + id, "pw", "닉네임" + id);
        ReflectionTestUtils.setField(member, "id", id);
        return member;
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