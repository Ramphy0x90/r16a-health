package dev.r16a.pulse.folder;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

@Entity
@Table(name = "folder")
public class Folder {

    @Id
    private UUID id;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "parent_id")
    private UUID parentId;

    @Column(nullable = false, length = 80)
    private String name;

    @Column(nullable = false)
    private int position;

    @Column(nullable = false)
    private boolean paused;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    // Eager because the controller maps this set after the read transaction has closed. The set is small.
    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "folder_channel", joinColumns = @JoinColumn(name = "folder_id"))
    @Column(name = "channel_id")
    private Set<UUID> channelIds = new HashSet<>();

    protected Folder() {
    }

    public Folder(UUID id, UUID userId, UUID parentId, String name, int position, Instant createdAt) {
        this.id = id;
        this.userId = userId;
        this.parentId = parentId;
        this.name = name;
        this.position = position;
        this.createdAt = createdAt;
    }

    public UUID getId() { return id; }
    public UUID getUserId() { return userId; }
    public UUID getParentId() { return parentId; }
    public void setParentId(UUID parentId) { this.parentId = parentId; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public int getPosition() { return position; }
    public void setPosition(int position) { this.position = position; }
    public boolean isPaused() { return paused; }
    public void setPaused(boolean paused) { this.paused = paused; }
    public Instant getCreatedAt() { return createdAt; }
    public Set<UUID> getChannelIds() { return channelIds; }
    public void setChannelIds(Set<UUID> channelIds) { this.channelIds = new HashSet<>(channelIds); }
}
