package com.team02.catservice.comment.controller;

import com.team02.catservice.comment.dto.CommentResponse;
import com.team02.catservice.comment.service.CommentLikeService;
import com.team02.catservice.global.response.ApiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/comments/{commentId}/likes")
public class CommentLikeController {

    private final CommentLikeService commentLikeService;

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<CommentResponse> addLike(@AuthenticationPrincipal Long memberId, @PathVariable Long commentId){
        CommentResponse response = this.commentLikeService.addLike(memberId, commentId);
        return ApiResponse.created("좋아요를 눌렀습니다.", response);
    }

    @DeleteMapping
    public ApiResponse<CommentResponse> cancelLike(@AuthenticationPrincipal Long memberId, @PathVariable Long commentId){
        CommentResponse response = this.commentLikeService.cancelLike(memberId, commentId);
        return ApiResponse.ok("좋아요를 취소했습니다.", response);
    }

}
