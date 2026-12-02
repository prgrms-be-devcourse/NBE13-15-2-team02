package com.team02.catservice.post.dto;

import com.team02.catservice.post.entity.Post;
import com.team02.catservice.post.entity.PostCategory;

import java.time.LocalDateTime;

public record PostSummaryResponse(
        Long postId,
        String title,
        PostCategory category,
        String nickname,
        int likeCount,
        LocalDateTime createdAt

) {

    public static PostSummaryResponse from(Post post){
        return new PostSummaryResponse(
                post.getId(),
                post.getTitle(),
                post.getCategory(),
                post.getMember().getDisplayNickname(),
                post.getLikeCount(),
                post.getCreatedAt()
        );
    }
}
