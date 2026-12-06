package com.tylercassidy.dispatcher.repository;

import com.tylercassidy.dispatcher.model.Message;
import com.tylercassidy.dispatcher.model.MessageStatus;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface MessageRepository extends JpaRepository<Message, UUID> {
	Optional<Message> findByIdempotencyKey(String key);

	Page<Message> findByStatus(MessageStatus status, Pageable pageable);

	@Query("""
		select m.id from Message m
		where m.status in (PENDING, RETRY_PENDING) and m.nextEligibleAt <= :now
		order by m.nextEligibleAt, m.id
		""")
	List<UUID> findEligibleIds(Instant now, Pageable pageable);

	@Query("""
		select m.id from Message m
		where m.status = PROCESSING and m.lastAttemptAt <= :cutoff
		order by m.lastAttemptAt, m.id
		""")
	List<UUID> findStaleIds(Instant cutoff, Pageable pageable);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select m from Message m where m.id = :id")
	Optional<Message> findForUpdate(UUID id);
}
