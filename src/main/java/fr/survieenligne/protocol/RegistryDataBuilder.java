package fr.survieenligne.protocol;

import fr.survieenligne.protocol.nbt.NbtTag;
import fr.survieenligne.protocol.nbt.NbtTag.NbtCompound;
import fr.survieenligne.protocol.nbt.NbtTag.NbtList;
import fr.survieenligne.protocol.nbt.NbtTag.NbtString;

/**
 * Construit le registre NBT envoyé durant l'état {@code CONFIGURATION} de Minecraft 1.20.4 :
 * dimensions ({@code overworld}), biomes ({@code plains}), types de chat et types de dégâts.
 */
public final class RegistryDataBuilder {

    private static final String[] VANILLA_DAMAGE_TYPES = {
            "arrow", "bad_respawn_point", "cactus", "cramming", "dragon_breath",
            "drown", "dry_out", "explosion", "fall", "falling_anvil",
            "falling_block", "falling_stalactite", "fireball", "fireworks", "fly_into_wall",
            "freeze", "generic", "generic_kill", "hot_floor", "in_fire",
            "in_wall", "indirect_magic", "lava", "lightning_bolt", "magic",
            "mob_attack", "mob_attack_no_aggro", "mob_projectile", "on_fire", "out_of_world",
            "outside_border", "player_attack", "player_explosion", "sonic_boom", "stalagmite",
            "starve", "sting", "sweet_berry_bush", "thorns", "thrown",
            "trident", "unattributed_fireball", "wither", "wither_skull"
    };

    private static final NbtCompound CACHED_REGISTRY = buildRegistryCompound();

    private RegistryDataBuilder() {}

    public static NbtCompound getRegistryCodec() {
        return CACHED_REGISTRY;
    }

    private static NbtCompound buildRegistryCompound() {
        NbtCompound root = new NbtCompound();
        root.put("minecraft:dimension_type", buildDimensionTypes());
        root.put("minecraft:worldgen/biome", buildBiomes());
        root.put("minecraft:chat_type", buildChatTypes());
        root.put("minecraft:damage_type", buildDamageTypes());
        return root;
    }

    private static NbtCompound buildDimensionTypes() {
        NbtCompound overworldElement = new NbtCompound()
                .putByte("piglin_safe", 0)
                .putByte("has_raids", 1)
                .putInt("monster_spawn_block_light_limit", 0)
                .putInt("monster_spawn_light_level", 7)
                .putByte("natural", 1)
                .putFloat("ambient_light", 0.0f)
                .putString("infiniburn", "#minecraft:infiniburn_overworld")
                .putByte("respawn_anchor_works", 0)
                .putByte("has_skylight", 1)
                .putByte("bed_works", 1)
                .putString("effects", "minecraft:overworld")
                .putInt("min_y", -64)
                .putInt("height", 384)
                .putInt("logical_height", 384)
                .putDouble("coordinate_scale", 1.0)
                .putByte("ultrawarm", 0)
                .putByte("has_ceiling", 0);

        NbtCompound entry = new NbtCompound()
                .putString("name", "minecraft:overworld")
                .putInt("id", 0)
                .put("element", overworldElement);

        NbtList values = new NbtList(NbtTag.TAG_COMPOUND).add(entry);
        return new NbtCompound()
                .putString("type", "minecraft:dimension_type")
                .put("value", values);
    }

    private static NbtCompound buildBiomes() {
        NbtCompound effects = new NbtCompound()
                .putInt("sky_color", 7907327)
                .putInt("water_fog_color", 329011)
                .putInt("fog_color", 12638463)
                .putInt("water_color", 4159204);

        NbtCompound plainsElement = new NbtCompound()
                .putByte("has_precipitation", 1)
                .putFloat("temperature", 0.8f)
                .putFloat("downfall", 0.4f)
                .put("effects", effects);

        NbtCompound entry = new NbtCompound()
                .putString("name", "minecraft:plains")
                .putInt("id", 0)
                .put("element", plainsElement);

        NbtList values = new NbtList(NbtTag.TAG_COMPOUND).add(entry);
        return new NbtCompound()
                .putString("type", "minecraft:worldgen/biome")
                .put("value", values);
    }

    private static NbtCompound buildChatTypes() {
        NbtList values = new NbtList(NbtTag.TAG_COMPOUND);
        values.add(chatEntry(0, "minecraft:chat", "chat.type.text"));
        values.add(chatEntry(1, "minecraft:say_command", "chat.type.announcement"));
        values.add(chatEntry(2, "minecraft:msg_command_incoming", "commands.message.display.incoming"));
        values.add(chatEntry(3, "minecraft:msg_command_outgoing", "commands.message.display.outgoing"));
        values.add(chatEntry(4, "minecraft:team_msg_command_incoming", "chat.type.team.text"));
        values.add(chatEntry(5, "minecraft:team_msg_command_outgoing", "chat.type.team.sent"));
        values.add(chatEntry(6, "minecraft:emote_command", "chat.type.emote"));

        return new NbtCompound()
                .putString("type", "minecraft:chat_type")
                .put("value", values);
    }

    private static NbtCompound chatEntry(int id, String name, String translationKey) {
        NbtList params = new NbtList(NbtTag.TAG_STRING)
                .add(new NbtString("sender"))
                .add(new NbtString("content"));

        NbtCompound decoration = new NbtCompound()
                .putString("translation_key", translationKey)
                .put("parameters", params);

        NbtCompound element = new NbtCompound()
                .put("chat", decoration)
                .put("narration", decoration);

        return new NbtCompound()
                .putString("name", name)
                .putInt("id", id)
                .put("element", element);
    }

    private static NbtCompound buildDamageTypes() {
        NbtList values = new NbtList(NbtTag.TAG_COMPOUND);
        for (int i = 0; i < VANILLA_DAMAGE_TYPES.length; i++) {
            String key = VANILLA_DAMAGE_TYPES[i];
            NbtCompound element = new NbtCompound()
                    .putString("message_id", key)
                    .putString("scaling", "when_caused_by_living_non_player")
                    .putFloat("exhaustion", 0.1f);
            values.add(new NbtCompound()
                    .putString("name", "minecraft:" + key)
                    .putInt("id", i)
                    .put("element", element));
        }

        return new NbtCompound()
                .putString("type", "minecraft:damage_type")
                .put("value", values);
    }
}
