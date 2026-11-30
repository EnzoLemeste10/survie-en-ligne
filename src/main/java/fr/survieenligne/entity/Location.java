package fr.survieenligne.entity;

import fr.survieenligne.world.ChunkPos;

/**
 * Position et orientation immuables d'un joueur dans le monde.
 */
public record Location(double x, double y, double z, float yaw, float pitch, boolean onGround) {

    public ChunkPos chunkPos() {
        return ChunkPos.fromBlock((int) Math.floor(x), (int) Math.floor(z));
    }

    public byte packedYaw() {
        return (byte) Math.floor((yaw % 360.0f) * 256.0f / 360.0f);
    }

    public byte packedPitch() {
        return (byte) Math.floor((pitch % 360.0f) * 256.0f / 360.0f);
    }

    public double distanceSquared(Location other) {
        double dx = x - other.x;
        double dy = y - other.y;
        double dz = z - other.z;
        return dx * dx + dy * dy + dz * dz;
    }
}
