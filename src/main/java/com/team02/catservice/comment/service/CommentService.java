package com.team02.catservice.comment.service;

import com.team02.catservice.comment.dto.CommentRequest;
import com.team02.catservice.comment.dto.CommentResponse;
import com.team02.catservice.comment.entity.Comment;
import com.team02.catservice.comment.repository.CommentLikeRepository;
import com.team02.catservice.comment.repository.CommentRepository;
import com.team02.catservice.global.exception.BusinessException;
import com.team02.catservice.global.exception.ErrorCode;
import com.team02.catservice.member.entity.Member;
import com.team02.catservice.member.service.MemberService;
import com.team02.catservice.post.entity.Post;
import com.team02.catservice.post.service.PostService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class CommentService {

    private final PostService postService;
    private final CommentRepository commentRepository;
    private final MemberService memberService;
    private final CommentLikeRepository commentLikeRepository;

    @Transactional
    public CommentResponse create(Long memberId, Long postId, CommentRequest request){
        Post post = this.postService.getPost(postId);

        Member member = this.memberService.getMember(memberId);

        Comment comment = new Comment(post, member, request.content());

        this.commentRepository.save(comment);

        return CommentResponse.from(comment);

    }

    @Transactional(readOnly = true)
    public Page<CommentResponse> getComments(Long postId, Pageable pageable){
        this.postService.getPost(postId);

        return this.commentRepository.findByPostId(postId, pageable).map(CommentResponse::from);
    }

    @Transactional(readOnly = true)
    public Comment getComment(Long commentId){
        return this.commentRepository.findById(commentId).orElseThrow(() -> new BusinessException(ErrorCode.COMMENT_NOT_FOUND));
    }

    @Transactional
    public CommentResponse update(Long memberId, Long commentId, CommentRequest request){
        Comment comment = getComment(commentId);

        comment.validateWriter(memberId);

        comment.updateContent(request.content());

        return CommentResponse.from(comment);
    }

    @Transactional
    public void delete(Long memberId, Long commentId){
        Comment comment = getComment(commentId);

        comment.validateWriter(memberId);

        this.commentLikeRepository.deleteByCommentId(commentId);

        this.commentRepository.delete(comment);
    }

    @Transactional
    public void deleteAllByPost(Long postId){
        this.commentLikeRepository.deleteByCommentPostId(postId);

        this.commentRepository.deleteByPostId(postId);
    }

}
