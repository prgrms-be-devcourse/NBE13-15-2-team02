package com.team02.catservice.comment.dto;

import com.team02.catservice.comment.entity.Comment;

import java.time.LocalDateTime;

public record CommentResponse(
        Long commentId,
        String content,
        Long memberId,
        String nickname,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {

    public static CommentResponse from(Comment comment){
        return new CommentResponse(
                comment.getId(),
                comment.getContent(),
                comment.getMember().getId(),
                comment.getMember().getNickname(), //TODO 탈퇴한 회원
                comment.getCreatedAt(),
                comment.getUpdatedAt()
        );
    }

}

