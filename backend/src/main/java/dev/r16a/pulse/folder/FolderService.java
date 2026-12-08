package dev.r16a.pulse.folder;

import dev.r16a.pulse.common.error.ApiException;
import dev.r16a.pulse.monitor.MonitorRepository;
import dev.r16a.pulse.notification.ChannelRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Service
public class FolderService {

    /** Folders nest at most three levels deep. They are root, child and grandchild. */
    public static final int MAX_DEPTH = 3;

    private final FolderRepository folders;
    private final MonitorRepository monitors;
    private final ChannelRepository channels;

    public FolderService(FolderRepository folders, MonitorRepository monitors, ChannelRepository channels) {
        this.folders = folders;
        this.monitors = monitors;
        this.channels = channels;
    }

    @Transactional(readOnly = true)
    public List<Folder> list(UUID userId) {
        return folders.findByUserIdOrderByPositionAscNameAsc(userId);
    }

    @Transactional
    public Folder create(UUID userId, String name, UUID parentId) {
        if (parentId != null) {
            Folder parent = owned(userId, parentId);
            if (depthOf(userId, parent) + 1 > MAX_DEPTH) {
                throw ApiException.badRequest("Folders can nest at most " + MAX_DEPTH + " levels deep.");
            }
        }
        int position = (int) folders.countByUserIdAndParentId(userId, parentId);
        Folder folder = new Folder(UUID.randomUUID(), userId, parentId, name.trim(), position, Instant.now());
        return folders.saveAndFlush(folder);
    }

    /**
     * Applies a rename and a move in one transaction, so a rejected move cannot leave the rename
     * committed. A request with neither field returns the folder unchanged.
     */
    @Transactional
    public Folder update(UUID userId, UUID id, String name, boolean moveRequested, UUID parentId,
                         boolean moveToRoot, Integer position) {
        Folder folder = null;
        if (name != null && !name.isBlank()) {
            folder = applyRename(userId, id, name);
        }
        if (moveRequested) {
            folder = applyReposition(userId, id, parentId, moveToRoot, position);
        }
        return folder != null ? folder : owned(userId, id);
    }

    private Folder applyRename(UUID userId, UUID id, String name) {
        Folder folder = owned(userId, id);
        folder.setName(name.trim());
        return folder;
    }

    private Folder applyReposition(UUID userId, UUID id, UUID parentId, boolean moveToRoot, Integer position) {
        Folder folder = owned(userId, id);
        if (moveToRoot && parentId == null) {
            folder.setParentId(null);
        }
        if (parentId != null && !moveToRoot) {
            Folder target = owned(userId, parentId);
            if (target.getId().equals(folder.getId()) || isDescendant(userId, target, folder.getId())) {
                throw ApiException.badRequest("A folder cannot be moved into itself or one of its subfolders.");
            }
            int newDepth = depthOf(userId, target) + 1 + heightOf(userId, folder);
            if (newDepth > MAX_DEPTH) {
                throw ApiException.badRequest("That move would nest folders deeper than " + MAX_DEPTH + " levels.");
            }
            folder.setParentId(target.getId());
        }
        if (position != null) {
            folder.setPosition(position);
        }
        return folder;
    }

    /** Replaces the folder's default channels. Each channel must belong to the same user. */
    @Transactional
    public Folder setChannels(UUID userId, UUID id, Set<UUID> channelIds) {
        Folder folder = owned(userId, id);
        for (UUID channelId : channelIds) {
            if (channels.findByIdAndUserId(channelId, userId).isEmpty()) {
                throw ApiException.badRequest("One of the channels does not exist.");
            }
        }
        folder.setChannelIds(channelIds);
        return folder;
    }

    /**
     * Pauses or resumes the folder and every folder and monitor below it. Monitors created later
     * inside a paused folder are paused on creation, see MonitorService.
     */
    @Transactional
    public Folder setPaused(UUID userId, UUID id, boolean paused) {
        Folder folder = owned(userId, id);
        Set<UUID> subtree = subtreeIds(userId, folder);
        for (Folder f : folders.findByUserIdOrderByPositionAscNameAsc(userId)) {
            if (subtree.contains(f.getId())) {
                f.setPaused(paused);
            }
        }
        monitors.setPausedForFolders(userId, subtree, paused);
        return folder;
    }

    /**
     * Deletes a folder. When it holds monitors or subfolders the caller must say what to do with
     * the monitors, because deleting them silently would throw away their history.
     */
    @Transactional
    public void delete(UUID userId, UUID id, MonitorDisposition disposition) {
        Folder folder = owned(userId, id);
        Set<UUID> subtree = subtreeIds(userId, folder);
        boolean hasContent = monitors.countByUserIdAndFolderIdIn(userId, subtree) > 0 || subtree.size() > 1;
        if (hasContent && disposition == null) {
            throw ApiException.badRequest("This folder is not empty. Choose whether to move its monitors to the parent or delete them.");
        }
        if (disposition == MonitorDisposition.DELETE) {
            monitors.deleteAllInFolders(userId, subtree);
            folders.deleteAll(folders.findByUserIdOrderByPositionAscNameAsc(userId).stream()
                    .filter(f -> subtree.contains(f.getId())).toList());
            return;
        }
        // Moving keeps the subtree. The subfolders rise one level, so the depth limit still holds.
        UUID parent = folder.getParentId();
        monitors.moveFolder(userId, folder.getId(), parent);
        for (Folder child : folders.findByUserIdOrderByPositionAscNameAsc(userId)) {
            if (folder.getId().equals(child.getParentId())) {
                child.setParentId(parent);
            }
        }
        folders.delete(folder);
    }

    public enum MonitorDisposition { MOVE_TO_PARENT, DELETE }

    /** Channels a monitor inherits from its folder chain, nearest folder first. */
    @Transactional(readOnly = true)
    public Set<UUID> inheritedChannels(UUID userId, UUID folderId) {
        Set<UUID> out = new HashSet<>();
        UUID current = folderId;
        Set<UUID> seen = new HashSet<>();
        while (current != null && seen.add(current)) {
            Folder f = folders.findByIdAndUserId(current, userId).orElse(null);
            if (f == null) {
                break;
            }
            out.addAll(f.getChannelIds());
            current = f.getParentId();
        }
        return out;
    }

    /** "Home / Edge / Gateway" style path used in notification messages. */
    @Transactional(readOnly = true)
    public String pathOf(UUID userId, UUID folderId) {
        if (folderId == null) {
            return "";
        }
        List<String> names = new ArrayList<>();
        UUID current = folderId;
        Set<UUID> seen = new HashSet<>();
        while (current != null && seen.add(current)) {
            Folder f = folders.findByIdAndUserId(current, userId).orElse(null);
            if (f == null) {
                break;
            }
            names.add(0, f.getName());
            current = f.getParentId();
        }
        return String.join(" / ", names);
    }

    Folder owned(UUID userId, UUID id) {
        return folders.findByIdAndUserId(id, userId).orElseThrow(ApiException::notFound);
    }

    private int depthOf(UUID userId, Folder folder) {
        int depth = 1;
        UUID parent = folder.getParentId();
        while (parent != null) {
            Folder p = folders.findByIdAndUserId(parent, userId).orElseThrow(ApiException::notFound);
            depth++;
            parent = p.getParentId();
            if (depth > MAX_DEPTH + 1) {
                break;
            }
        }
        return depth;
    }

    /** How many levels exist below this folder, counting the folder itself as one. */
    private int heightOf(UUID userId, Folder folder) {
        int height = 1;
        for (Folder child : childrenOf(userId, folder.getId())) {
            height = Math.max(height, 1 + heightOf(userId, child));
        }
        return height;
    }

    private boolean isDescendant(UUID userId, Folder candidate, UUID ancestorId) {
        UUID parent = candidate.getParentId();
        Set<UUID> seen = new HashSet<>();
        while (parent != null && seen.add(parent)) {
            if (parent.equals(ancestorId)) {
                return true;
            }
            parent = folders.findByIdAndUserId(parent, userId).map(Folder::getParentId).orElse(null);
        }
        return false;
    }

    private Set<UUID> subtreeIds(UUID userId, Folder root) {
        Set<UUID> out = new HashSet<>();
        List<Folder> stack = new ArrayList<>(List.of(root));
        while (!stack.isEmpty()) {
            Folder f = stack.remove(stack.size() - 1);
            if (out.add(f.getId())) {
                stack.addAll(childrenOf(userId, f.getId()));
            }
        }
        return out;
    }

    private List<Folder> childrenOf(UUID userId, UUID parentId) {
        return folders.findByUserIdOrderByPositionAscNameAsc(userId).stream()
                .filter(f -> parentId.equals(f.getParentId()))
                .toList();
    }
}
