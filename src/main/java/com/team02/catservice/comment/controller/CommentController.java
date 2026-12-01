package com.team02.catservice.comment.controller;

import com.team02.catservice.comment.dto.CommentRequest;
import com.team02.catservice.comment.dto.CommentResponse;
import com.team02.catservice.comment.service.CommentService;
import com.team02.catservice.global.response.ApiResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1")
public class CommentController {

    private final CommentService commentService;

    @PostMapping("/posts/{postId}/comments")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<CommentResponse> create(@AuthenticationPrincipal Long memberId, @PathVariable Long postId, @Valid @RequestBody CommentRequest request){
        CommentResponse commentResponse = this.commentService.create(memberId, postId, request);
        return ApiResponse.created("댓글을 작성했습니다.", commentResponse);
    }
}
