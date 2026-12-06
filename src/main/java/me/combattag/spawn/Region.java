package me.combattag.spawn;

import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.util.BoundingBox;

/** A square (on X/Z), full-height protected area around a center block. */
public final class Region {

    private final String worldName;
    private final int centerX;
    private final int centerY;
    private final int centerZ;
    private final int radius;

    public Region(String worldName, int centerX, int centerY, int centerZ, int radius) {
        this.worldName = worldName;
        this.centerX = centerX;
        this.centerY = centerY;
        this.centerZ = centerZ;
        this.radius = radius;
    }

    public boolean contains(World world, int x, int z) {
        return world != null
                && world.getName().equals(worldName)
                && Math.abs(x - centerX) <= radius
                && Math.abs(z - centerZ) <= radius;
    }

    public boolean contains(Location loc) {
        return loc != null && contains(loc.getWorld(), loc.getBlockX(), loc.getBlockZ());
    }

    public boolean contains(Block block) {
        return block != null && contains(block.getWorld(), block.getX(), block.getZ());
    }

    public BoundingBox box(World world) {
        return new BoundingBox(
                centerX - radius, world.getMinHeight(), centerZ - radius,
                centerX + radius + 1, world.getMaxHeight(), centerZ + radius + 1);
    }

    public String worldName() { return worldName; }
    public int centerX() { return centerX; }
    public int centerY() { return centerY; }
    public int centerZ() { return centerZ; }
    public int radius() { return radius; }
}
