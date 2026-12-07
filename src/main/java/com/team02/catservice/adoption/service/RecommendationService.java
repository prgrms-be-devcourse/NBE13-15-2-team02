package com.team02.catservice.adoption.service;

import com.team02.catservice.adoption.dto.RecommendationResult;
import com.team02.catservice.adoption.dto.RecommendedCatResponse;
import com.team02.catservice.adoption.dto.ScoreResult;
import com.team02.catservice.adoption.dto.ScoringTag;
import com.team02.catservice.adoption.repository.AdoptionRequestRepository;
import com.team02.catservice.cat.dto.ScoredCatCandidate;
import com.team02.catservice.cat.service.CatService;
import com.team02.catservice.tag.dto.TagResponse;
import com.team02.catservice.tag.entity.TagType;
import com.team02.catservice.tag.service.PreferredTagService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@Transactional(readOnly = true)
public class RecommendationService {
    private final CatService catService;
    private final PreferredTagService preferredTagService;
    private final AdoptionRequestRepository adoptionRequestRepository;
    private final RecommendationScorer recommendationScorer;

    @Autowired
    public RecommendationService(
            CatService catService,
            PreferredTagService preferredTagService,
            AdoptionRequestRepository adoptionRequestRepository,
            RecommendationScorer recommendationScorer
    ) {
        this.catService = catService;
        this.preferredTagService = preferredTagService;
        this.adoptionRequestRepository = adoptionRequestRepository;
        this.recommendationScorer = recommendationScorer;
    }

    /**
     * [1] 회원에게 맞는 고양이를 점수순으로 추천한다. 선호 태그가 없으면 최근 등록순이 된다 (26.11.27/안형빈)
     * <p>
     * [성능 개선, 26.12.03] 점수 계산과 정렬·개수 제한을 DB(CatService/CatRepository)에서 처리한다.
     * 전체 후보를 자바 메모리에 올리지 않고, 반환된 상위 size마리에 대해서만 matchedTags(추천 이유)를 계산한다.
     */
    public RecommendationResult getRecommendations(Long memberId, int size) {
        /* [1-1] 내 선호 태그를 조회한다. */
        List<TagResponse> preferredTags = preferredTagService.getPreferredTags(memberId);

        /* [1-2] 내가 신청한 적이 있는 고양이는 신청 상태와 무관하게 후보에서 뺀다. */
        Set<Long> appliedCatIds = new HashSet<>(adoptionRequestRepository.findCatIdsByApplicantId(memberId));

        /* [1-3] 선호 태그가 없으면 점수 계산 없이 최근 등록순으로 채운다. */
        if (preferredTags.isEmpty()) {
            List<RecommendedCatResponse> recent = catService.getRecentAvailableCats(memberId, appliedCatIds, size)
                    .stream()
                    .map(cat -> new RecommendedCatResponse(cat.getId(), cat.getName(), 0, List.of()))
                    .toList();
            return new RecommendationResult(recent, false);
        }

        /* [1-4] 선호 태그를 성격·외모 id로 나눈다. (DB 쿼리가 두 목록을 따로 받음) */
        List<Long> personalityTagIds = preferredTags.stream()
                .filter(tag -> tag.type() == TagType.PERSONALITY)
                .map(TagResponse::tagId)
                .toList();
        List<Long> appearanceTagIds = preferredTags.stream()
                .filter(tag -> tag.type() == TagType.APPEARANCE)
                .map(TagResponse::tagId)
                .toList();

        /* [1-5] DB에서 점수 계산 + 정렬 + 상위 size개. 후보는 최근 등록 N마리 안에서만 본다. */
        List<ScoredCatCandidate> scored = catService.getTopRecommendationCandidates(
                memberId,
                personalityTagIds,
                appearanceTagIds,
                appliedCatIds,
                CatService.DEFAULT_CANDIDATE_POOL_SIZE,
                size
        );

        /* [1-6] 상위 size마리에 대해서만 태그를 조회해 matchedTags(추천 이유)를 계산한다. */
        List<Long> topCatIds = scored.stream().map(ScoredCatCandidate::catId).toList();
        Map<Long, List<TagResponse>> tagsByCatId = catService.getTagsByCatIds(topCatIds);
        Set<ScoringTag> preferredScoringTags = preferredTags.stream()
                .map(tag -> new ScoringTag(tag.name(), tag.type()))
                .collect(Collectors.toSet());

        List<RecommendedCatResponse> recommendations = scored.stream()
                .map(candidate -> {
                    Set<ScoringTag> catTags = tagsByCatId.getOrDefault(candidate.catId(), List.of()).stream()
                            .map(tag -> new ScoringTag(tag.name(), tag.type()))
                            .collect(Collectors.toSet());
                    ScoreResult scoreResult = recommendationScorer.calculate(preferredScoringTags, catTags);
                    return new RecommendedCatResponse(candidate.catId(), candidate.name(), candidate.score(), scoreResult.matchedTags());
                })
                .toList();

        return new RecommendationResult(recommendations, true);
    }
}
