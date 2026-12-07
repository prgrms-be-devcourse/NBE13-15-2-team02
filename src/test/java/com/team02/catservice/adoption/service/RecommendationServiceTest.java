package com.team02.catservice.adoption.service;

import com.team02.catservice.adoption.dto.RecommendationResult;
import com.team02.catservice.adoption.dto.RecommendedCatResponse;
import com.team02.catservice.adoption.repository.AdoptionRequestRepository;
import com.team02.catservice.cat.dto.ScoredCatCandidate;
import com.team02.catservice.cat.entity.Cat;
import com.team02.catservice.cat.service.CatService;
import com.team02.catservice.tag.dto.TagResponse;
import com.team02.catservice.tag.entity.TagType;
import com.team02.catservice.tag.service.PreferredTagService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * [성능 개선, 26.12.03] 점수 계산·정렬·개수 제한은 CatService/CatRepository(DB)로 옮겨졌다.
 * 이 서비스가 지금 책임지는 건: 선호 태그를 성격·외모 id로 나눠 넘기기, 신청한 고양이 제외 목록 전달,
 * 반환된 상위 N개에 대해서만 matchedTags(추천 이유) 계산하기, 선호 태그 유무 분기.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("추천 서비스 (getRecommendations)")
class RecommendationServiceTest {

    private static final LocalDateTime BASE = LocalDateTime.of(2026, 11, 27, 12, 0);

    @Mock
    private CatService catService;

    @Mock
    private PreferredTagService preferredTagService;

    @Mock
    private AdoptionRequestRepository adoptionRequestRepository;

    private RecommendationService recommendationService;

    @BeforeEach
    void setUp() {
        recommendationService = new RecommendationService(
                catService,
                preferredTagService,
                adoptionRequestRepository,
                new RecommendationScorer());
    }

    /** 명세서 계산 예의 선호 태그: 개냥이, 얌전함(성격), 장모(외모) */
    private List<TagResponse> preferredTags() {
        return List.of(
                new TagResponse(7L, "개냥이", TagType.PERSONALITY),
                new TagResponse(8L, "얌전함", TagType.PERSONALITY),
                new TagResponse(1L, "장모", TagType.APPEARANCE));
    }

    private Cat cat(Long id, String name, LocalDateTime createdAt) {
        Cat cat = mock(Cat.class);
        lenient().when(cat.getId()).thenReturn(id);
        lenient().when(cat.getName()).thenReturn(name);
        lenient().when(cat.getCreatedAt()).thenReturn(createdAt);
        return cat;
    }

    @Test
    @DisplayName("선호 태그를 성격·외모 id로 나눠 CatService에 넘기고, DB가 돌려준 순서·점수 그대로 쓰되 matchedTags를 채운다")
    void queries_db_with_split_tag_ids_and_fills_matched_tags() {
        when(preferredTagService.getPreferredTags(1L)).thenReturn(preferredTags());
        when(adoptionRequestRepository.findCatIdsByApplicantId(1L)).thenReturn(List.of(99L));

        // DB가 이미 점수순으로 정렬해서 돌려준다고 가정 (나비 6점, 치즈 5점)
        when(catService.getTopRecommendationCandidates(
                eq(1L), anyList(), anyList(), anyCollection(), anyInt(), eq(10)))
                .thenReturn(List.of(
                        new ScoredCatCandidate(12L, "나비", BASE, 6),
                        new ScoredCatCandidate(7L, "치즈", BASE, 5)));

        when(catService.getTagsByCatIds(List.of(12L, 7L))).thenReturn(Map.of(
                12L, List.of(
                        new TagResponse(7L, "개냥이", TagType.PERSONALITY),
                        new TagResponse(8L, "얌전함", TagType.PERSONALITY),
                        new TagResponse(2L, "단모", TagType.APPEARANCE)),
                7L, List.of(
                        new TagResponse(7L, "개냥이", TagType.PERSONALITY),
                        new TagResponse(1L, "장모", TagType.APPEARANCE),
                        new TagResponse(3L, "치즈", TagType.APPEARANCE))
        ));

        RecommendationResult result = recommendationService.getRecommendations(1L, 10);

        // 성격/외모 id가 올바르게 나뉘어 넘어갔는지
        ArgumentCaptor<List<Long>> personalityCaptor = ArgumentCaptor.forClass(List.class);
        ArgumentCaptor<List<Long>> appearanceCaptor = ArgumentCaptor.forClass(List.class);
        ArgumentCaptor<Collection<Long>> excludedCaptor = ArgumentCaptor.forClass(Collection.class);
        verify(catService).getTopRecommendationCandidates(
                eq(1L), personalityCaptor.capture(), appearanceCaptor.capture(),
                excludedCaptor.capture(), eq(CatService.DEFAULT_CANDIDATE_POOL_SIZE), eq(10));
        assertThat(personalityCaptor.getValue()).containsExactlyInAnyOrder(7L, 8L);
        assertThat(appearanceCaptor.getValue()).containsExactly(1L);
        assertThat(excludedCaptor.getValue()).containsExactly(99L);

        // DB가 준 순서·점수를 그대로 쓰고, matchedTags만 새로 채움
        assertThat(result.hasPreferredTags()).isTrue();
        assertThat(result.cats()).extracting(RecommendedCatResponse::name).containsExactly("나비", "치즈");
        assertThat(result.cats()).extracting(RecommendedCatResponse::score).containsExactly(6, 5);
        assertThat(result.cats().get(0).matchedTags()).containsExactlyInAnyOrder("개냥이", "얌전함");
        assertThat(result.cats().get(1).matchedTags()).containsExactlyInAnyOrder("개냥이", "장모");
    }

    @Test
    @DisplayName("선호 태그가 없으면 getRecentAvailableCats를 쓰고, 점수 0·matchedTags 빈 리스트로 돌려준다")
    void uses_recent_available_cats_when_no_preferred_tags() {
        List<Cat> recentCats = List.of(cat(2L, "최근", BASE), cat(3L, "중간", BASE.minusDays(1)));
        when(preferredTagService.getPreferredTags(1L)).thenReturn(List.of());
        when(adoptionRequestRepository.findCatIdsByApplicantId(1L)).thenReturn(List.of());
        when(catService.getRecentAvailableCats(eq(1L), anyCollection(), eq(10))).thenReturn(recentCats);

        RecommendationResult result = recommendationService.getRecommendations(1L, 10);

        assertThat(result.hasPreferredTags()).isFalse();
        assertThat(result.cats()).extracting(RecommendedCatResponse::name).containsExactly("최근", "중간");
        assertThat(result.cats()).extracting(RecommendedCatResponse::score).containsOnly(0);
        assertThat(result.cats()).allMatch(c -> c.matchedTags().isEmpty());
        verify(catService, never())
                .getTopRecommendationCandidates(anyLong(), anyList(), anyList(), anyCollection(), anyInt(), anyInt());
    }

    @Test
    @DisplayName("이미 신청한 고양이 id 목록을 CatService에 그대로 전달한다")
    void passes_applied_cat_ids_through() {
        when(preferredTagService.getPreferredTags(1L)).thenReturn(preferredTags());
        when(adoptionRequestRepository.findCatIdsByApplicantId(1L)).thenReturn(List.of(5L, 6L));
        when(catService.getTopRecommendationCandidates(eq(1L), anyList(), anyList(), anyCollection(), anyInt(), anyInt()))
                .thenReturn(List.of());
        when(catService.getTagsByCatIds(List.of())).thenReturn(Map.of());

        recommendationService.getRecommendations(1L, 10);

        ArgumentCaptor<Collection<Long>> excludedCaptor = ArgumentCaptor.forClass(Collection.class);
        verify(catService).getTopRecommendationCandidates(eq(1L), anyList(), anyList(), excludedCaptor.capture(), anyInt(), anyInt());
        assertThat(excludedCaptor.getValue()).containsExactlyInAnyOrder(5L, 6L);
    }

    @Test
    @DisplayName("후보가 없으면 빈 목록을 돌려준다")
    void returns_empty_when_no_candidates() {
        when(preferredTagService.getPreferredTags(1L)).thenReturn(preferredTags());
        when(adoptionRequestRepository.findCatIdsByApplicantId(1L)).thenReturn(List.of());
        when(catService.getTopRecommendationCandidates(eq(1L), anyList(), anyList(), anyCollection(), anyInt(), anyInt()))
                .thenReturn(List.of());
        when(catService.getTagsByCatIds(List.of())).thenReturn(Map.of());

        RecommendationResult result = recommendationService.getRecommendations(1L, 10);

        assertThat(result.cats()).isEmpty();
        assertThat(result.hasPreferredTags()).isTrue();
    }

    @Test
    @DisplayName("size를 그대로 CatService에 넘긴다 (개수 제한은 DB가 함)")
    void passes_size_through() {
        when(preferredTagService.getPreferredTags(1L)).thenReturn(preferredTags());
        when(adoptionRequestRepository.findCatIdsByApplicantId(1L)).thenReturn(List.of());
        when(catService.getTopRecommendationCandidates(eq(1L), anyList(), anyList(), anyCollection(), anyInt(), eq(3)))
                .thenReturn(List.of());
        when(catService.getTagsByCatIds(List.of())).thenReturn(Map.of());

        recommendationService.getRecommendations(1L, 3);

        verify(catService).getTopRecommendationCandidates(eq(1L), anyList(), anyList(), anyCollection(), anyInt(), eq(3));
    }

    @Test
    @DisplayName("자유 태그는 선호 태그로 설정될 수 없으므로 성격·외모 목록에 섞이지 않는다")
    void only_personality_and_appearance_ids_are_sent() {
        when(preferredTagService.getPreferredTags(1L)).thenReturn(preferredTags());
        when(adoptionRequestRepository.findCatIdsByApplicantId(1L)).thenReturn(List.of());
        when(catService.getTopRecommendationCandidates(eq(1L), anyList(), anyList(), anyCollection(), anyInt(), anyInt()))
                .thenReturn(List.of());
        when(catService.getTagsByCatIds(List.of())).thenReturn(Map.of());

        recommendationService.getRecommendations(1L, 10);

        ArgumentCaptor<List<Long>> personalityCaptor = ArgumentCaptor.forClass(List.class);
        ArgumentCaptor<List<Long>> appearanceCaptor = ArgumentCaptor.forClass(List.class);
        verify(catService).getTopRecommendationCandidates(
                eq(1L), personalityCaptor.capture(), appearanceCaptor.capture(), anyCollection(), anyInt(), anyInt());
        assertThat(personalityCaptor.getValue()).hasSize(2);
        assertThat(appearanceCaptor.getValue()).hasSize(1);
        assertThat(personalityCaptor.getValue()).doesNotContainAnyElementsOf(appearanceCaptor.getValue());
    }
}
