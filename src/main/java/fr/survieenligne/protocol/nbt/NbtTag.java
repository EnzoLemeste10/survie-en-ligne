package fr.survieenligne.protocol.nbt;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Représentation typée du format binaire NBT (Named Binary Tag) de Minecraft
 * exploitant les {@code sealed interface} et {@code record} de Java 21.
 */
public sealed interface NbtTag permits
        NbtTag.NbtByte,
        NbtTag.NbtShort,
        NbtTag.NbtInt,
        NbtTag.NbtLong,
        NbtTag.NbtFloat,
        NbtTag.NbtDouble,
        NbtTag.NbtByteArray,
        NbtTag.NbtString,
        NbtTag.NbtList,
        NbtTag.NbtCompound,
        NbtTag.NbtIntArray,
        NbtTag.NbtLongArray {

    byte TAG_END = 0;
    byte TAG_BYTE = 1;
    byte TAG_SHORT = 2;
    byte TAG_INT = 3;
    byte TAG_LONG = 4;
    byte TAG_FLOAT = 5;
    byte TAG_DOUBLE = 6;
    byte TAG_BYTE_ARRAY = 7;
    byte TAG_STRING = 8;
    byte TAG_LIST = 9;
    byte TAG_COMPOUND = 10;
    byte TAG_INT_ARRAY = 11;
    byte TAG_LONG_ARRAY = 12;

    byte typeId();

    record NbtByte(byte value) implements NbtTag {
        @Override
        public byte typeId() { return TAG_BYTE; }
    }

    record NbtShort(short value) implements NbtTag {
        @Override
        public byte typeId() { return TAG_SHORT; }
    }

    record NbtInt(int value) implements NbtTag {
        @Override
        public byte typeId() { return TAG_INT; }
    }

    record NbtLong(long value) implements NbtTag {
        @Override
        public byte typeId() { return TAG_LONG; }
    }

    record NbtFloat(float value) implements NbtTag {
        @Override
        public byte typeId() { return TAG_FLOAT; }
    }

    record NbtDouble(double value) implements NbtTag {
        @Override
        public byte typeId() { return TAG_DOUBLE; }
    }

    record NbtByteArray(byte[] value) implements NbtTag {
        @Override
        public byte typeId() { return TAG_BYTE_ARRAY; }
    }

    record NbtString(String value) implements NbtTag {
        @Override
        public byte typeId() { return TAG_STRING; }
    }

    record NbtList(byte elementType, List<NbtTag> elements) implements NbtTag {
        public NbtList(byte elementType) {
            this(elementType, new ArrayList<>());
        }

        public NbtList add(NbtTag tag) {
            elements.add(tag);
            return this;
        }

        @Override
        public byte typeId() { return TAG_LIST; }
    }

    record NbtCompound(Map<String, NbtTag> entries) implements NbtTag {
        public NbtCompound() {
            this(new LinkedHashMap<>());
        }

        public NbtCompound put(String key, NbtTag tag) {
            entries.put(key, tag);
            return this;
        }

        public NbtCompound putByte(String key, int value) {
            return put(key, new NbtByte((byte) value));
        }

        public NbtCompound putBoolean(String key, boolean value) {
            return put(key, new NbtByte((byte) (value ? 1 : 0)));
        }

        public NbtCompound putShort(String key, int value) {
            return put(key, new NbtShort((short) value));
        }

        public NbtCompound putInt(String key, int value) {
            return put(key, new NbtInt(value));
        }

        public NbtCompound putLong(String key, long value) {
            return put(key, new NbtLong(value));
        }

        public NbtCompound putFloat(String key, float value) {
            return put(key, new NbtFloat(value));
        }

        public NbtCompound putDouble(String key, double value) {
            return put(key, new NbtDouble(value));
        }

        public NbtCompound putString(String key, String value) {
            return put(key, new NbtString(value));
        }

        public NbtCompound putLongArray(String key, long[] values) {
            return put(key, new NbtLongArray(values));
        }

        public NbtTag get(String key) {
            return entries.get(key);
        }

        @Override
        public byte typeId() { return TAG_COMPOUND; }
    }

    record NbtIntArray(int[] value) implements NbtTag {
        @Override
        public byte typeId() { return TAG_INT_ARRAY; }
    }

    record NbtLongArray(long[] value) implements NbtTag {
        @Override
        public byte typeId() { return TAG_LONG_ARRAY; }
    }
}
