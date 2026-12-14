package io.inkHeart.repository;

import io.inkHeart.entity.JournalEntry;
import io.inkHeart.entity.User;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/**
 * The list queries only return entries whose time capsule has opened (visibleAfter <= now).
 * Locked entries are never sent to the client before their date.
 */
@Transactional
public interface JournalEntryRepository extends JpaRepository<JournalEntry, Long> {

    @Query("""
            select e from JournalEntry e
            where e.user.email = :email
              and (e.visibleAfter is null or e.visibleAfter <= :now)
            """)
    List<JournalEntry> findAllVisibleByUserEmail(@Param("email") String email, @Param("now") LocalDateTime now);

    @Query("""
            select e from JournalEntry e
            where e.user = :user
              and (e.visibleAfter is null or e.visibleAfter <= :now)
            order by e.createdAt desc
            """)
    List<JournalEntry> findVisibleByUserNewestFirst(@Param("user") User user, @Param("now") LocalDateTime now, Pageable pageable);

    // createdAt >= from AND createdAt <= to
    @Query("""
            select e from JournalEntry e
            where e.user = :user
              and e.createdAt between :from and :to
              and (e.visibleAfter is null or e.visibleAfter <= :now)
            """)
    List<JournalEntry> findVisibleByUserAndCreatedAtBetween(@Param("user") User user,
                                                            @Param("from") LocalDateTime from,
                                                            @Param("to") LocalDateTime to,
                                                            @Param("now") LocalDateTime now);

    // Not filtered: the service decides what a locked entry allows (delete yes, read or edit no).
    Optional<JournalEntry> findByIdAndUser(Long id, User user);
}
