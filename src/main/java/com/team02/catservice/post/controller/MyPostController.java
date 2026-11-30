package com.team02.catservice.post.controller;

import com.team02.catservice.global.response.ApiResponse;
import com.team02.catservice.global.response.PageResponse;
import com.team02.catservice.post.dto.PostSummaryResponse;
import com.team02.catservice.post.service.PostService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RequiredArgsConstructor
@RestController
@RequestMapping("/api/v1/members/me/posts")
public class MyPostController {

    private final PostService postService;

    @GetMapping
    public ApiResponse<PageResponse<PostSummaryResponse>>
    getMyPosts(@AuthenticationPrincipal Long memberId, @PageableDefault(sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable){
        Page<PostSummaryResponse> myPosts = this.postService.getMyPosts(memberId, pageable);
        PageResponse<PostSummaryResponse> pageResponse = PageResponse.from(myPosts);
        return ApiResponse.ok("내가 쓴 글을 조회했습니다.", pageResponse);
    }
}
