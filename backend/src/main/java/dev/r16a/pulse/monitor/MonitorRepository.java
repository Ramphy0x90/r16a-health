package dev.r16a.pulse.monitor;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface MonitorRepository extends JpaRepository<Monitor, UUID> {

    Optional<Monitor> findByIdAndUserId(UUID id, UUID userId);

    List<Monitor> findByUserIdOrderByNameAsc(UUID userId);

    Optional<Monitor> findByHeartbeatTokenHash(String tokenHash);

    long countByUserIdAndFolderIdIn(UUID userId, Collection<UUID> folderIds);

    @Modifying
    @Query("update Monitor m set m.paused = :paused where m.userId = :userId and m.folderId in :folders")
    int setPausedForFolders(@Param("userId") UUID userId, @Param("folders") Collection<UUID> folders,
                            @Param("paused") boolean paused);

    @Modifying
    @Query("delete from Monitor m where m.userId = :userId and m.folderId in :folders")
    int deleteAllInFolders(@Param("userId") UUID userId, @Param("folders") Collection<UUID> folders);

    @Modifying
    @Query("update Monitor m set m.folderId = :parent where m.userId = :userId and m.folderId = :folder")
    int moveFolder(@Param("userId") UUID userId, @Param("folder") UUID folder, @Param("parent") UUID parent);
}
