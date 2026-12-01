package com.team02.catservice.comment.service;

import com.team02.catservice.comment.dto.CommentRequest;
import com.team02.catservice.comment.dto.CommentResponse;
import com.team02.catservice.comment.entity.Comment;
import com.team02.catservice.comment.repository.CommentRepository;
import com.team02.catservice.member.entity.Member;
import com.team02.catservice.member.service.MemberService;
import com.team02.catservice.post.entity.Post;
import com.team02.catservice.post.service.PostService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class CommentService {

    private final PostService postService;
    private final CommentRepository commentRepository;
    private final MemberService memberService;

    @Transactional
    public CommentResponse create(Long memberId, Long postId, CommentRequest request){
        Post post = this.postService.getPost(postId);

        Member member = this.memberService.getMember(memberId);

        Comment comment = new Comment(post, member, request.content());

        this.commentRepository.save(comment);

        return CommentResponse.from(comment);

    }


}
