package com.team02.catservice.cat.repository;


import com.team02.catservice.cat.entity.Cat;
import com.team02.catservice.cat.entity.CatAdoptionStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface CatRepository extends JpaRepository<Cat, Long>, JpaSpecificationExecutor<Cat> {

    // GET /members/me/cats
    Page<Cat> findAllByMemberId(Long memberId, Pageable pageable);

    // 비관적 락
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from Cat c where c.id = :catId")
    Optional<Cat> findByIdForUpdate(@Param("catId") Long catId);

    // 추천 후보: 입양 가능(status)하고 내가 등록하지 않은 고양이를 태그까지 한 번에 조회
    /**
     * &#064;Deprecated  추가 - 새 추천 쿼리로 대체
     * @deprecated 추천 후보를 전부 메모리에 올리는 방식이라 고양이가 많아지면 터진다.
     * findTopScoredCandidates / findRecentAvailable로 대체한다.
     * RecommendationService(adoption)에서 새 메서드로 바꿔야한다.
     */
    @Deprecated
    @Query("""
            select distinct c from Cat c
            left join fetch c.catTags ct
            left join fetch ct.tag
            where c.adoptionStatus = :status
            and c.member.id <> :memberId
            """)
    List<Cat> findAllWithTagsByStatusExcludingMember(@Param("status") CatAdoptionStatus staus,
                                                     @Param("memberId") Long memberId);

    // - 추천 성능 개선 -

    /**
     * 추천 후보 점수를 DB에서 계산해 상위 size마리만 가져온다. (선호 태그가 있는 회원용)
     * <p>
     * [1단계: 후보 풀] 안쪽 서브쿼리 pool
     * 입양 가능하고, 내가 등록하지 않았고, 이미 신청한 고양이가 아닌 것 중 최근 등록순 candidatePoolSize마리.
     * (adoption_status, created_at) 인덱스를 타서 오래된 고양이까지 다 읽지 않는다.
     * <p>
     * [2단계: 점수 계산] 바깥 쿼리
     * 풀의 고양이마다 cat_tag를 붙여 선호 태그와 겹치는 태그만 센다.
     * - 성격 태그면 personalityWeight점, 외모 태그면 appearanceWeight점을 더한다.
     * - LEFT JOIN이라 겹치는 태그가 하나도 없는 고양이도 0점으로 남는다.
     *   (선호 태그가 맞는 고양이가 size마리보다 적을 때 최근 고양이로 채우기 위해서 남긴다)
     * - JOIN 조건에 tag_id IN (...)을 넣어서, 선호 태그가 아닌 태그 행은 처음부터 붙이지 않는다.
     * <p>
     * [3단계: 정렬과 자르기] 점수 내림차순 → 등록 시각 내림차순 → id 내림차순, 상위 size개.
     * <p>
     * [네이티브 쿼리인 이유]
     * JPQL은 FROM 절 서브쿼리에 LIMIT을 거는 표현이 제한적이라 MySQL SQL로 직접 쓴다.
     * 그래서 엔티티 필드명이 아니라 실제 테이블·컬럼명(cat, cat_tag, adoption_status...)을 쓴다.
     * <p>
     * IN (:목록)에 빈 목록이 들어가면 SQL 문법 오류가 난다.
     * 빈 목록 처리는 CatService.getTopRecommendationCandidates에서 한다.
     * <p>
     * 반환은 행마다 [cat_id, name, created_at, score] 배열이다.
     * 네이티브 쿼리는 DB 드라이버에 따라 숫자·날짜 타입이 달라질 수 있어서, 변환은 서비스에서 한다.
     */
    @Query(value = """
            SELECT pool.id, pool.name, pool.created_at,
                   COALESCE(SUM(CASE
                                    WHEN ct.tag_id IN (:personalityTagIds) THEN :personalityWeight
                                    WHEN ct.tag_id IN (:appearanceTagIds) THEN :appearanceWeight
                                    ELSE 0
                                END), 0) AS score
            FROM (
                SELECT c.id, c.name, c.created_at
                FROM cat c
                WHERE c.adoption_status = 'AVAILABLE'
                  AND c.member_id <> :memberId
                  AND c.id NOT IN (:excludedCatIds)
                ORDER BY c.created_at DESC, c.id DESC
                LIMIT :candidatePoolSize
            ) pool
            LEFT JOIN cat_tag ct
                   ON ct.cat_id = pool.id
                  AND (ct.tag_id IN (:personalityTagIds) OR ct.tag_id IN (:appearanceTagIds))
            GROUP BY pool.id, pool.name, pool.created_at
            ORDER BY score DESC, pool.created_at DESC, pool.id DESC
            LIMIT :size
            """, nativeQuery = true)
    List<Object[]> findTopScoredCandidates(@Param("memberId") Long memberId,
                                           @Param("personalityTagIds") Collection<Long> personalityTagIds,
                                           @Param("appearanceTagIds") Collection<Long> appearanceTagIds,
                                           @Param("personalityWeight") int personalityWeight,
                                           @Param("appearanceWeight") int appearanceWeight,
                                           @Param("excludedCatIds") Collection<Long> excludedCatIds,
                                           @Param("candidatePoolSize") int candidatePoolSize,
                                           @Param("size") int size);

    /**
     * 입양 가능한 고양이를 최근 등록순으로 가져온다. (선호 태그가 없는 회원용)
     * <p>
     * 개수 제한은 Pageable(PageRequest.of(0, size))로 건다. 반환이 List라 count 쿼리는 나가지 않는다.
     * 태그 컬렉션을 fetch join하지 않아서 페이징이 DB의 LIMIT으로 처리된다(메모리 페이징 없음).
     * 같은 시각에 등록된 고양이의 순서가 실행할 때마다 바뀌지 않도록 id를 2차 정렬 기준으로 둔다.
     */
    @Query("""
            select c from Cat c
            where c.adoptionStatus = com.team02.catservice.cat.entity.CatAdoptionStatus.AVAILABLE
              and c.member.id <> :memberId
              and c.id not in :excludedCatIds
            order by c.createdAt desc, c.id desc
            """)
    List<Cat> findRecentAvailable(@Param("memberId") Long memberId,
                                  @Param("excludedCatIds") Collection<Long> excludedCatIds,
                                  Pageable pageable);
}
