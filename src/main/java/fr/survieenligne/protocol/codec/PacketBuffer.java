package fr.survieenligne.protocol.codec;

import fr.survieenligne.protocol.nbt.NbtIO;
import fr.survieenligne.protocol.nbt.NbtTag;
import fr.survieenligne.world.BlockPos;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.BitSet;
import java.util.UUID;

/**
 * Tampon binaire dédié aux types de données du protocole Minecraft (VarInt, VarLong,
 * chaînes UTF-8 préfixées, UUID, positions 64-bit, BitSet, NBT réseau).
 */
public final class PacketBuffer {

    private final ByteArrayOutputStream outBytes;
    private final DataOutputStream out;
    private final DataInputStream in;

    /** Crée un tampon en écriture. */
    public PacketBuffer() {
        this.outBytes = new ByteArrayOutputStream(128);
        this.out = new DataOutputStream(outBytes);
        this.in = null;
    }

    /** Crée un tampon en lecture sur un tableau d'octets. */
    public PacketBuffer(byte[] data) {
        this.outBytes = null;
        this.out = null;
        this.in = new DataInputStream(new ByteArrayInputStream(data));
    }

    public byte[] toByteArray() {
        if (outBytes == null) {
            throw new IllegalStateException("Tampon ouvert en lecture seule");
        }
        return outBytes.toByteArray();
    }

    // ==================== ÉCRITURE ====================

    public PacketBuffer writeByte(int value) throws IOException {
        out.writeByte(value);
        return this;
    }

    public PacketBuffer writeBoolean(boolean value) throws IOException {
        out.writeBoolean(value);
        return this;
    }

    public PacketBuffer writeShort(int value) throws IOException {
        out.writeShort(value);
        return this;
    }

    public PacketBuffer writeInt(int value) throws IOException {
        out.writeInt(value);
        return this;
    }

    public PacketBuffer writeLong(long value) throws IOException {
        out.writeLong(value);
        return this;
    }

    public PacketBuffer writeFloat(float value) throws IOException {
        out.writeFloat(value);
        return this;
    }

    public PacketBuffer writeDouble(double value) throws IOException {
        out.writeDouble(value);
        return this;
    }

    public PacketBuffer writeBytes(byte[] bytes) throws IOException {
        out.write(bytes);
        return this;
    }

    public PacketBuffer writeByteArray(byte[] bytes) throws IOException {
        writeVarInt(bytes.length);
        out.write(bytes);
        return this;
    }

    public PacketBuffer writeVarInt(int value) throws IOException {
        writeVarInt(out, value);
        return this;
    }

    public PacketBuffer writeVarLong(long value) throws IOException {
        int iterations = 0;
        while (true) {
            if ((value & ~0x7FL) == 0) {
                out.writeByte((int) value);
                return this;
            }
            out.writeByte((int) ((value & 0x7FL) | 0x80L));
            value >>>= 7;
            if (++iterations > 10) {
                throw new IOException("VarLong trop grand");
            }
        }
    }

    public PacketBuffer writeString(String value) throws IOException {
        byte[] utf8 = value.getBytes(StandardCharsets.UTF_8);
        writeVarInt(utf8.length);
        out.write(utf8);
        return this;
    }

    public PacketBuffer writeUuid(UUID uuid) throws IOException {
        out.writeLong(uuid.getMostSignificantBits());
        out.writeLong(uuid.getLeastSignificantBits());
        return this;
    }

    public PacketBuffer writePosition(BlockPos pos) throws IOException {
        out.writeLong(pos.toPackedLong());
        return this;
    }

    public PacketBuffer writeBitSet(BitSet bitSet) throws IOException {
        long[] longs = bitSet.toLongArray();
        writeVarInt(longs.length);
        for (long l : longs) {
            out.writeLong(l);
        }
        return this;
    }

    public PacketBuffer writeNetworkNbt(NbtTag tag) throws IOException {
        NbtIO.writeNetwork(out, tag);
        return this;
    }

    // ==================== LECTURE ====================

    public byte readByte() throws IOException {
        return in.readByte();
    }

    public int readUnsignedByte() throws IOException {
        return in.readUnsignedByte();
    }

    public boolean readBoolean() throws IOException {
        return in.readBoolean();
    }

    public short readShort() throws IOException {
        return in.readShort();
    }

    public int readUnsignedShort() throws IOException {
        return in.readUnsignedShort();
    }

    public int readInt() throws IOException {
        return in.readInt();
    }

    public long readLong() throws IOException {
        return in.readLong();
    }

    public float readFloat() throws IOException {
        return in.readFloat();
    }

    public double readDouble() throws IOException {
        return in.readDouble();
    }

    public byte[] readBytes(int length) throws IOException {
        byte[] buf = new byte[length];
        in.readFully(buf);
        return buf;
    }

    public int readVarInt() throws IOException {
        return readVarInt(in);
    }

    public long readVarLong() throws IOException {
        long value = 0;
        int position = 0;
        while (true) {
            int currentByte = in.read();
            if (currentByte == -1) {
                throw new EOFException("Fin de flux inattendue lors de la lecture d'un VarLong");
            }
            value |= (long) (currentByte & 0x7F) << position;
            if ((currentByte & 0x80) == 0) {
                return value;
            }
            position += 7;
            if (position >= 64) {
                throw new IOException("VarLong dépasse 64 bits");
            }
        }
    }

    public String readString(int maxLength) throws IOException {
        int byteLen = readVarInt();
        if (byteLen < 0 || byteLen > maxLength * 4) {
            throw new IOException("Longueur de chaîne invalide : " + byteLen);
        }
        byte[] utf8 = readBytes(byteLen);
        String result = new String(utf8, StandardCharsets.UTF_8);
        if (result.length() > maxLength) {
            throw new IOException("Chaîne trop longue : " + result.length() + " > " + maxLength);
        }
        return result;
    }

    public UUID readUuid() throws IOException {
        long msb = in.readLong();
        long lsb = in.readLong();
        return new UUID(msb, lsb);
    }

    public BlockPos readPosition() throws IOException {
        return BlockPos.fromPackedLong(in.readLong());
    }

    public int readableBytes() throws IOException {
        return in.available();
    }

    // ==================== UTILITAIRES STATIQUES ====================

    public static void writeVarInt(DataOutputStream out, int value) throws IOException {
        while (true) {
            if ((value & ~0x7F) == 0) {
                out.writeByte(value);
                return;
            }
            out.writeByte((value & 0x7F) | 0x80);
            value >>>= 7;
        }
    }

    public static int readVarInt(InputStream in) throws IOException {
        int value = 0;
        int position = 0;
        while (true) {
            int currentByte = in.read();
            if (currentByte == -1) {
                throw new EOFException("Connexion fermée par le pair");
            }
            value |= (currentByte & 0x7F) << position;
            if ((currentByte & 0x80) == 0) {
                return value;
            }
            position += 7;
            if (position >= 32) {
                throw new IOException("VarInt dépasse 5 octets");
            }
        }
    }

    public static int varIntSize(int value) {
        int size = 1;
        while ((value & ~0x7F) != 0) {
            value >>>= 7;
            size++;
        }
        return size;
    }
}
