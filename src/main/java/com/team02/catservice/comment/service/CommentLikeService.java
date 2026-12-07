package com.team02.catservice.comment.service;

import com.team02.catservice.comment.dto.CommentResponse;
import com.team02.catservice.comment.entity.Comment;
import com.team02.catservice.comment.entity.CommentLike;
import com.team02.catservice.comment.repository.CommentLikeRepository;
import com.team02.catservice.global.exception.BusinessException;
import com.team02.catservice.global.exception.ErrorCode;
import com.team02.catservice.member.entity.Member;
import com.team02.catservice.member.service.MemberService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class CommentLikeService {

    private final CommentLikeRepository commentLikeRepository;
    private final CommentService commentService;
    private final MemberService memberService;

    @Transactional
    public CommentResponse addLike(Long memberId, Long commentId){
        Comment comment = this.commentService.getComment(commentId);

        if (this.commentLikeRepository.existsByCommentIdAndMemberId(commentId, memberId)){
            throw new BusinessException(ErrorCode.ALREADY_LIKED);
        }

        Member member = this.memberService.getMember(memberId);

        CommentLike commentLike = new CommentLike(comment, member);

        this.commentLikeRepository.save(commentLike);

        comment.increaseLikeCount();

        return CommentResponse.from(comment);
    }

    @Transactional
    public CommentResponse cancelLike(Long memberId, Long commentId){
        Comment comment = this.commentService.getComment(commentId);

        CommentLike commentLike = this.commentLikeRepository.findByCommentIdAndMemberId(commentId, memberId)
                .orElseThrow(() -> new BusinessException(ErrorCode.LIKE_NOT_FOUND));

        this.commentLikeRepository.delete(commentLike);

        comment.decreaseLikeCount();

        return CommentResponse.from(comment);
    }
}
