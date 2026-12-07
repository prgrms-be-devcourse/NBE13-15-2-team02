package com.team02.catservice.comment.controller;

import com.team02.catservice.comment.dto.CommentRequest;
import com.team02.catservice.comment.dto.CommentResponse;
import com.team02.catservice.comment.service.CommentService;
import com.team02.catservice.global.response.ApiResponse;
import com.team02.catservice.global.response.PageResponse;
import jakarta.validation.Valid;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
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

    @GetMapping("/posts/{postId}/comments")
    public ApiResponse<PageResponse<CommentResponse>> getComments(@PathVariable Long postId, @PageableDefault(sort = "createdAt", direction = Sort.Direction.ASC) Pageable pageable){
        Page<CommentResponse> comments = this.commentService.getComments(postId, pageable);
        PageResponse<CommentResponse> pageResponse = PageResponse.from(comments);
        return ApiResponse.ok("댓글 목록을 조회했습니다.", pageResponse);
    }

    @PatchMapping("/comments/{commentId}")
    public ApiResponse<CommentResponse> updateComment(@AuthenticationPrincipal Long memberId, @PathVariable Long commentId, @Valid @RequestBody CommentRequest request){
        CommentResponse commentResponse = this.commentService.update(memberId, commentId, request);
        return ApiResponse.ok("댓글을 수정했습니다.", commentResponse);
    }

    @DeleteMapping("/comments/{commentId}")
    public ApiResponse<Void> deleteComment(@AuthenticationPrincipal Long memberId, @PathVariable Long commentId){
        this.commentService.delete(memberId, commentId);
        return ApiResponse.ok("댓글을 삭제했습니다.");
    }
}
