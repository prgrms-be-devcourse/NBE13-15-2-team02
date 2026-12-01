package com.team02.catservice.comment.repository;

import com.team02.catservice.comment.entity.Comment;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CommentRepository extends JpaRepository<Comment, Long> {

    @EntityGraph(attributePaths = "member")
    Page<Comment> findByPostId(Long postId, Pageable pageable);

    void deleteByPostId(Long postId);
}
