package com.team02.catservice.cat.dto;

import java.time.LocalDateTime;

/** 추천 후보 고양이와 DB에서 계산한 추천 점수. (adoption 추천용) */
public record ScoredCatCandidate(
        Long catId,
        String name,
        LocalDateTime createdAt,
        int score
) {
}
