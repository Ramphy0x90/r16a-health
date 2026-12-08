package dev.r16a.pulse.maintenance;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface MaintenanceWindowRepository extends JpaRepository<MaintenanceWindow, UUID> {

    List<MaintenanceWindow> findByUserIdOrderByStartsAtDesc(UUID userId);

    Optional<MaintenanceWindow> findByIdAndUserId(UUID id, UUID userId);
}
