package com.thang.nihongo.notification_service.broadcast;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

public interface BroadcastRepository extends JpaRepository<Broadcast, Long> {
    Page<Broadcast> findByAudienceIn(java.util.Collection<String> audiences, Pageable pageable);
    Page<Broadcast> findByActor(String actor, Pageable pageable);
}
