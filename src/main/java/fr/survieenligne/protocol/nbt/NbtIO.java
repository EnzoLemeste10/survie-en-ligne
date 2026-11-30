package fr.survieenligne.protocol.nbt;

import java.io.DataInput;
import java.io.DataOutput;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Sérialisation et désérialisation binaire NBT (format classique nommé et format Network NBT 1.20.2+ sans nom racine).
 */
public final class NbtIO {

    private NbtIO() {}

    /** Écrit un tag NBT au format réseau 1.20.2+ (typeId suivi directement du contenu, sans nom racine). */
    public static void writeNetwork(DataOutput out, NbtTag tag) throws IOException {
        out.writeByte(tag.typeId());
        writePayload(out, tag);
    }

    /** Lit un tag NBT au format réseau 1.20.2+. */
    public static NbtTag readNetwork(DataInput in) throws IOException {
        byte typeId = in.readByte();
        if (typeId == NbtTag.TAG_END) {
            return null;
        }
        return readPayload(in, typeId);
    }

    /** Écrit un tag NBT nommé classique (ex. fichier sur disque). */
    public static void writeNamed(DataOutput out, String name, NbtTag tag) throws IOException {
        out.writeByte(tag.typeId());
        writeNbtString(out, name);
        writePayload(out, tag);
    }

    /** Lit un tag NBT nommé classique. */
    public static NbtTag readNamed(DataInput in) throws IOException {
        byte typeId = in.readByte();
        if (typeId == NbtTag.TAG_END) {
            return null;
        }
        readNbtString(in); // nom racine ignoré
        return readPayload(in, typeId);
    }

    /** Crée un composant texte NBT (utilisé dans les paquets Chat / Disconnect en 1.20.4). */
    public static NbtTag.NbtCompound textComponent(String text, String color) {
        NbtTag.NbtCompound compound = new NbtTag.NbtCompound().putString("text", text);
        if (color != null && !color.isBlank()) {
            compound.putString("color", color);
        }
        return compound;
    }

    private static void writePayload(DataOutput out, NbtTag tag) throws IOException {
        switch (tag) {
            case NbtTag.NbtByte b -> out.writeByte(b.value());
            case NbtTag.NbtShort s -> out.writeShort(s.value());
            case NbtTag.NbtInt i -> out.writeInt(i.value());
            case NbtTag.NbtLong l -> out.writeLong(l.value());
            case NbtTag.NbtFloat f -> out.writeFloat(f.value());
            case NbtTag.NbtDouble d -> out.writeDouble(d.value());
            case NbtTag.NbtByteArray ba -> {
                out.writeInt(ba.value().length);
                out.write(ba.value());
            }
            case NbtTag.NbtString s -> writeNbtString(out, s.value());
            case NbtTag.NbtList list -> {
                byte elemType = list.elements().isEmpty() ? NbtTag.TAG_END : list.elementType();
                out.writeByte(elemType);
                out.writeInt(list.elements().size());
                for (NbtTag elem : list.elements()) {
                    writePayload(out, elem);
                }
            }
            case NbtTag.NbtCompound compound -> {
                for (Map.Entry<String, NbtTag> entry : compound.entries().entrySet()) {
                    out.writeByte(entry.getValue().typeId());
                    writeNbtString(out, entry.getKey());
                    writePayload(out, entry.getValue());
                }
                out.writeByte(NbtTag.TAG_END);
            }
            case NbtTag.NbtIntArray ia -> {
                out.writeInt(ia.value().length);
                for (int v : ia.value()) {
                    out.writeInt(v);
                }
            }
            case NbtTag.NbtLongArray la -> {
                out.writeInt(la.value().length);
                for (long v : la.value()) {
                    out.writeLong(v);
                }
            }
        }
    }

    private static NbtTag readPayload(DataInput in, byte typeId) throws IOException {
        return switch (typeId) {
            case NbtTag.TAG_BYTE -> new NbtTag.NbtByte(in.readByte());
            case NbtTag.TAG_SHORT -> new NbtTag.NbtShort(in.readShort());
            case NbtTag.TAG_INT -> new NbtTag.NbtInt(in.readInt());
            case NbtTag.TAG_LONG -> new NbtTag.NbtLong(in.readLong());
            case NbtTag.TAG_FLOAT -> new NbtTag.NbtFloat(in.readFloat());
            case NbtTag.TAG_DOUBLE -> new NbtTag.NbtDouble(in.readDouble());
            case NbtTag.TAG_BYTE_ARRAY -> {
                int len = in.readInt();
                byte[] arr = new byte[len];
                in.readFully(arr);
                yield new NbtTag.NbtByteArray(arr);
            }
            case NbtTag.TAG_STRING -> new NbtTag.NbtString(readNbtString(in));
            case NbtTag.TAG_LIST -> {
                byte elemType = in.readByte();
                int len = in.readInt();
                List<NbtTag> elements = new ArrayList<>(Math.max(0, len));
                for (int i = 0; i < len; i++) {
                    elements.add(readPayload(in, elemType));
                }
                yield new NbtTag.NbtList(elemType, elements);
            }
            case NbtTag.TAG_COMPOUND -> {
                Map<String, NbtTag> entries = new LinkedHashMap<>();
                while (true) {
                    byte entryType = in.readByte();
                    if (entryType == NbtTag.TAG_END) {
                        break;
                    }
                    String key = readNbtString(in);
                    entries.put(key, readPayload(in, entryType));
                }
                yield new NbtTag.NbtCompound(entries);
            }
            case NbtTag.TAG_INT_ARRAY -> {
                int len = in.readInt();
                int[] arr = new int[len];
                for (int i = 0; i < len; i++) {
                    arr[i] = in.readInt();
                }
                yield new NbtTag.NbtIntArray(arr);
            }
            case NbtTag.TAG_LONG_ARRAY -> {
                int len = in.readInt();
                long[] arr = new long[len];
                for (int i = 0; i < len; i++) {
                    arr[i] = in.readLong();
                }
                yield new NbtTag.NbtLongArray(arr);
            }
            default -> throw new IOException("Type NBT inconnu : " + typeId);
        };
    }

    private static void writeNbtString(DataOutput out, String s) throws IOException {
        byte[] bytes = s.getBytes(StandardCharsets.UTF_8);
        out.writeShort(bytes.length);
        out.write(bytes);
    }

    private static String readNbtString(DataInput in) throws IOException {
        int len = in.readUnsignedShort();
        byte[] bytes = new byte[len];
        in.readFully(bytes);
        return new String(bytes, StandardCharsets.UTF_8);
    }
}
