package com.team02.catservice.post.repository;

import com.team02.catservice.post.entity.Post;
import org.springframework.data.domain.Page;
import org.springframework.data.jpa.repository.JpaRepository;

import java.awt.print.Pageable;
import java.util.List;

public interface PostRepository extends JpaRepository<Post, Long> {

    List<Post> findByCatId(Long catId);

    Page<Post> findByMemberId(Long memberId, Pageable pageable);
}
