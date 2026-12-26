package com.dwurdy.dawnmine.generation;

import com.dwurdy.dawnmine.topology.TopoPos;
import java.util.List;

/**
 * Stands in for the mod's class of this name, which also holds the geometry of the first cave system and needs
 * Minecraft's classes for it. {@link HubBuilder} only uses these three types.
 */
public final class SegmentGeometry {
    public enum BlockKind { OPEN, MARKER }

    /** One block of the hub: open space, or the block state named by {@code blockId}. */
    public record BlockOperation(TopoPos position, BlockKind kind, String blockId) {
        public BlockOperation(TopoPos position, BlockKind kind) {
            this(position, kind, "");
        }
    }

    public record SegmentPlan(String id, List<BlockOperation> operations) { }

    private SegmentGeometry() { }
}
