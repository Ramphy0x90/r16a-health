package dev.r16a.pulse.notification;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ChannelRepository extends JpaRepository<Channel, UUID> {

    Optional<Channel> findByIdAndUserId(UUID id, UUID userId);

    List<Channel> findByUserIdOrderByNameAsc(UUID userId);
}
