/*
 * This file is part of packetevents - https://github.com/retrooper/packetevents
 * Copyright (C) 2025 retrooper and contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */

package com.github.retrooper.packetevents.protocol.item;

import com.github.retrooper.packetevents.manager.server.ServerVersion;
import com.github.retrooper.packetevents.protocol.component.PatchableComponentMap;
import com.github.retrooper.packetevents.protocol.item.type.ItemType;
import com.github.retrooper.packetevents.protocol.item.type.ItemTypes;
import com.github.retrooper.packetevents.protocol.nbt.NBTCompound;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import com.github.retrooper.packetevents.wrapper.PacketWrapper;
import org.jetbrains.annotations.Nullable;

public final class ItemStackSerialization {

    private ItemStackSerialization() {
    }

    public static ItemStack readOptionalTemplate(PacketWrapper<?> wrapper) {
        if (wrapper.getServerVersion().isOlderThan(ServerVersion.V_26_1)) {
            return read(wrapper);
        }
        if (wrapper.readBoolean()) {
            return readTemplate0(wrapper);
        }
        return ItemStack.EMPTY;
    }

    public static ItemStack readTemplate(PacketWrapper<?> wrapper) {
        if (wrapper.getServerVersion().isOlderThan(ServerVersion.V_26_1)) {
            return read(wrapper);
        }
        return readTemplate0(wrapper);
    }

    public static ItemStack readTemplate0(PacketWrapper<?> wrapper) {
        ItemType item = wrapper.readMappedEntity(ItemTypes.getRegistry());
        int count = wrapper.readVarInt();
        PatchableComponentMap components = PatchableComponentMap.read(wrapper, item, false);
        ItemStack ret = ItemStack.builder().type(item).amount(count).components(components).build();
        if (ret.isEmpty()) {
            throw new IllegalStateException("Can't read empty item stack template: " + ret);
        }
        return ret;
    }

    public static void writeOptionalTemplate(PacketWrapper<?> wrapper, ItemStack stack) {
        if (wrapper.getServerVersion().isOlderThan(ServerVersion.V_26_1)) {
            write(wrapper, stack);
            return;
        }
        if (!stack.isEmpty()) {
            wrapper.writeBoolean(true);
            writeTemplate0(wrapper, stack);
        } else {
            wrapper.writeBoolean(false);
        }
    }

    public static void writeTemplate(PacketWrapper<?> wrapper, ItemStack stack) {
        if (wrapper.getServerVersion().isOlderThan(ServerVersion.V_26_1)) {
            write(wrapper, stack);
        } else {
            writeTemplate0(wrapper, stack);
        }
    }

    private static void writeTemplate0(PacketWrapper<?> wrapper, ItemStack stack) {
        if (stack.isEmpty()) {
            throw new IllegalStateException("Can't write empty item stack template: " + stack);
        }
        wrapper.writeMappedEntity(stack.getType());
        wrapper.writeVarInt(stack.getAmount());
        PatchableComponentMap.write(wrapper, stack, false);
    }

    public static ItemStack read(PacketWrapper<?> wrapper) {
        return wrapper.getServerVersion().isNewerThanOrEquals(ServerVersion.V_1_20_5)
                ? readModern(wrapper) : readLegacy(wrapper);
    }

    public static void write(PacketWrapper<?> wrapper, @Nullable ItemStack stack) {
        ItemStack replacedStack = stack == null ? ItemStack.EMPTY : stack;
        if (wrapper.getServerVersion().isNewerThanOrEquals(ServerVersion.V_1_20_5)) {
            writeModern(wrapper, replacedStack);
        } else {
            writeLegacy(wrapper, replacedStack);
        }
    }

    /**
     * Removed with 1.20.5
     */
    private static ItemStack readLegacy(PacketWrapper<?> wrapper) {
        boolean v1_13_2 = wrapper.getServerVersion().isNewerThanOrEquals(ServerVersion.V_1_13_2);
        if (v1_13_2 && !wrapper.readBoolean()) {
            return ItemStack.EMPTY;
        }
        int typeId = v1_13_2 ? wrapper.readVarInt() : wrapper.readShort();
        if (typeId < 0 && !v1_13_2) { // 1.13.2 doesn't have this logic
            return ItemStack.EMPTY;
        }

        ClientVersion version = wrapper.getServerVersion().toClientVersion();
        ItemType type = ItemTypes.getRegistry().getByIdOrThrow(version, typeId);
        int amount = wrapper.readByte();
        int legacyData = version.isOlderThan(ClientVersion.V_1_13) ? wrapper.readShort() : -1;
        NBTCompound nbt = wrapper.readNBT();
        return ItemStack.builder().type(type).amount(amount)
                .nbt(nbt).legacyData(legacyData)
                .wrapper(wrapper).build();
    }

    /**
     * Resolves the item id used by the pre-1.13 packet format for the given item type.
     * <p>
     * Items that were split up into separate types in 1.13 (colored variants, beds, dyes, ...)
     * are resolved through their {@code white_*} counterpart, which is the item that carried the
     * base id together with a data value in pre-1.13 versions, which allows resolving
     * their pre-1.13 equivalent item id (e.g. {@code gray_stained_glass_pane} → the base
     * {@code stained_glass_pane} id 160). If no legacy id can be resolved, -1 is returned.
     *
     * @param type    the item type
     * @param version the target legacy version
     * @return the legacy item id, or -1 if the type has no pre-1.13 representation — callers
     * must fall back to air instead of emitting a guessed id
     */
    public static int getLegacyItemId(ItemType type, ClientVersion version) {
        if (!type.isRegistered()) {
            return -1;
        }
        int directId = type.getId(version);
        if (directId > 0) {
            return directId;
        }
        String family = getColoredVariantFamily(type);
        if (family == null) {
            return -1;
        }
        ItemType base = ItemTypes.getByName("white_" + family);
        int baseId = base == null ? -1 : base.getId(version);
        return baseId > 0 ? baseId : -1;
    }

    /**
     * Resolves the item data (damage/color) used by the pre-1.13 packet format for the given
     * item type and stack.
     * <p>
     * If the stack doesn't carry explicit legacy data, the data is derived from the type's
     * 1.13 combined id ({@code base-id * 16 + data}), so e.g. {@code gray_stained_glass_pane}
     * resolves to the damage value 7.
     *
     * @param type              the item type
     * @param currentLegacyData the stack's legacy data, or a negative value if unset
     * @return the legacy item data, guaranteed to be >= 0
     */
    public static int getLegacyItemData(ItemType type, ClientVersion version, int currentLegacyData) {
        if (currentLegacyData >= 0) {
            return currentLegacyData;
        }
        if (!type.isRegistered() || type.getId(version) > 0) {
            return 0;
        }
        return Math.max(0, getColoredVariantIndex(type));
    }

    /**
     * Pre-1.13 data values follow the color order below, and the 1.13 ids of a given family are
     * assigned in that same order, so the color index doubles as the legacy data value.
     */
    private static final String[] LEGACY_COLOR_ORDER = {
            "white", "orange", "magenta", "light_blue", "yellow", "lime", "pink", "gray",
            "light_gray", "cyan", "purple", "blue", "brown", "green", "red", "black"};

    /**
     * @return the color index of a {@code <color>_<family>} type, or -1 when the type is not a
     * colored variant
     */
    private static int getColoredVariantIndex(ItemType type) {
        String family = getColoredVariantFamily(type);
        if (family == null) {
            return -1;
        }
        String name = type.getName().getKey();
        String color = name.substring(0, name.length() - family.length() - 1);
        for (int i = 0; i < LEGACY_COLOR_ORDER.length; i++) {
            if (LEGACY_COLOR_ORDER[i].equals(color)) {
                return i;
            }
        }
        return -1;
    }

    /**
     * @return the family name of a {@code <color>_<family>} type, or null when the type is not
     * a colored variant
     */
    private static @Nullable String getColoredVariantFamily(ItemType type) {
        if (!type.isRegistered()) {
            return null;
        }
        String name = type.getName().getKey();
        for (String color : LEGACY_COLOR_ORDER) {
            if (name.length() > color.length() + 1
                    && name.startsWith(color)
                    && name.charAt(color.length()) == '_') {
                return name.substring(color.length() + 1);
            }
        }
        return null;
    }

    /**
     * Removed with 1.20.5
     */
    private static void writeLegacy(PacketWrapper<?> wrapper, ItemStack stack) {
        if (wrapper.getServerVersion().isOlderThan(ServerVersion.V_1_13_2)) {
            ClientVersion version = wrapper.getServerVersion().toClientVersion();
            int typeId = stack.isEmpty() ? -1 : getLegacyItemId(stack.getType(), version);
            wrapper.writeShort(typeId);
            if (typeId != -1) {
                wrapper.writeByte(stack.getAmount());
                if (wrapper.getServerVersion().isOlderThan(ServerVersion.V_1_13)) {
                    wrapper.writeShort(getLegacyItemData(stack.getType(), version, stack.getLegacyData()));
                }
                wrapper.writeNBT(stack.getNBT());
            }
        } else if (stack.isEmpty()) {
            wrapper.writeBoolean(false);
        } else {
            wrapper.writeBoolean(true);
            wrapper.writeMappedEntity(stack.getType());
            wrapper.writeByte(stack.getAmount());
            wrapper.writeNBT(stack.getNBT());
        }
    }

    /**
     * Added with 1.20.5
     */
    public static ItemStack readModern(PacketWrapper<?> wrapper) {
        return readModern(wrapper, false);
    }

    /**
     * Added with 1.21.5
     */
    public static ItemStack readUntrusted(PacketWrapper<?> wrapper) {
        return readModern(wrapper, true);
    }

    private static ItemStack readModern(PacketWrapper<?> wrapper, boolean lengthPrefixed) {
        int count = wrapper.readVarInt();
        if (count <= 0) {
            return ItemStack.EMPTY;
        }
        ItemType item = wrapper.readMappedEntity(ItemTypes.getRegistry());
        PatchableComponentMap components = PatchableComponentMap.read(wrapper, item, lengthPrefixed);
        return ItemStack.builder().type(item).amount(count).components(components).wrapper(wrapper).build();
    }

    /**
     * Added with 1.20.5
     */
    public static void writeModern(PacketWrapper<?> wrapper, ItemStack stack) {
        writeModern(wrapper, stack, false);
    }

    /**
     * Added with 1.21.5
     */
    public static void writeUntrusted(PacketWrapper<?> wrapper, ItemStack stack) {
        writeModern(wrapper, stack, true);
    }

    private static void writeModern(PacketWrapper<?> wrapper, ItemStack stack, boolean lengthPrefixed) {
        if (stack.isEmpty()) {
            wrapper.writeByte(0);
            return;
        }
        wrapper.writeVarInt(stack.getAmount());
        wrapper.writeMappedEntity(stack.getType());
        PatchableComponentMap.write(wrapper, stack, lengthPrefixed);
    }
}
