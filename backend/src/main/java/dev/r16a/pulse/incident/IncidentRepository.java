package dev.r16a.pulse.incident;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface IncidentRepository extends JpaRepository<Incident, UUID> {

    Optional<Incident> findFirstByMonitorIdAndResolvedAtIsNull(UUID monitorId);

    Optional<Incident> findByIdAndUserId(UUID id, UUID userId);
}
