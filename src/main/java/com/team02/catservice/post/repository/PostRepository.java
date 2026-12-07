package com.team02.catservice.post.repository;

import com.team02.catservice.post.entity.Post;
import com.team02.catservice.post.entity.PostCategory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface PostRepository extends JpaRepository<Post, Long> {

    List<Post> findByCatId(Long catId);

    Page<Post> findByMemberId(Long memberId, Pageable pageable);

    @EntityGraph(attributePaths = "member")
    @Query("select p from Post p " +
            "where (:category is null or p.category = :category) " +
            "and (:keyword is null or p.title like concat('%', :keyword, '%') " +
            "or p.content like concat('%', :keyword, '%')) " +
            "and (:tag is null or exists (" +
            "select pt from PostTag pt where pt.post = p and pt.tag.name = :tag)) ")
    Page<Post> search(@Param("category")PostCategory postCategory,
                      @Param("keyword")String keyword,
                      @Param("tag") String tag,
                      Pageable pageable);
}
