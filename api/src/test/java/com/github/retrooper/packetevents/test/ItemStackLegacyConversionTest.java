package com.github.retrooper.packetevents.test;

import com.github.retrooper.packetevents.protocol.item.ItemStackSerialization;
import com.github.retrooper.packetevents.protocol.item.type.ItemType;
import com.github.retrooper.packetevents.protocol.item.type.ItemTypes;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Covers the pre-1.13 (id, data) resolution used when a 1.13+ item type has to be written in the
 * legacy item stack format.
 */
public class ItemStackLegacyConversionTest {

    private static final ClientVersion LEGACY = ClientVersion.V_1_12_2;

    private static final String[] COLORS = {
            "white", "orange", "magenta", "light_blue", "yellow", "lime", "pink", "gray",
            "light_gray", "cyan", "purple", "blue", "brown", "green", "red", "black"};

    @Test
    @DisplayName("known pre-1.13 items resolve to their flattened base id and data")
    public void testKnownLegacyIds() {
        assertLegacy("stone", 1, 0);
        assertLegacy("white_wool", 35, 0);
        assertLegacy("red_wool", 35, 14);
        assertLegacy("black_wool", 35, 15);
        assertLegacy("white_stained_glass_pane", 160, 0);
        assertLegacy("gray_stained_glass_pane", 160, 7);
        assertLegacy("red_concrete", 251, 14);
        assertLegacy("black_banner", 425, 15);
        assertLegacy("red_terracotta", 159, 14);
        assertLegacy("white_carpet", 171, 0);
    }

    @Test
    @DisplayName("types with no pre-1.13 representation return -1 instead of a guessed id")
    public void testUnsupportedTypesResolveToNothing() {
        // 1.12 dyes carry their own damage table and beds were a block, so neither family may be
        // resolved through the white_* base
        assertLegacyUnsupported("red_dye");
        assertLegacyUnsupported("gray_bed");
    }

    @Test
    @DisplayName("every resolved legacy id exists in the target version mapping")
    public void testResolvedIdsExistInTargetVersion() {
        for (ItemType type : ItemTypes.values()) {
            int id = ItemStackSerialization.getLegacyItemId(type, LEGACY);
            if (id < 0) {
                continue;
            }
            assertNotNull(ItemTypes.getById(LEGACY, id),
                    "resolved id " + id + " for " + type.getName().getKey()
                            + " is not a valid item in " + LEGACY);
            int data = ItemStackSerialization.getLegacyItemData(type, LEGACY, -1);
            assertTrue(data >= 0 && data <= 15,
                    "legacy data " + data + " out of range for " + type.getName().getKey());
        }
    }

    @Test
    @DisplayName("1.13 ids of a color family are ordered like the legacy data values")
    public void testColorFamiliesFollowLegacyOrder() {
        int checked = 0;
        for (ItemType type : ItemTypes.values()) {
            String name = type.getName().getKey();
            for (int colorIndex = 0; colorIndex < COLORS.length; colorIndex++) {
                String color = COLORS[colorIndex];
                if (!name.startsWith(color + "_")) {
                    continue;
                }
                String family = name.substring(color.length() + 1);
                ItemType white = ItemTypes.getByName("white_" + family);
                if (white == null) {
                    continue;
                }
                int whiteCount = white.getId(ClientVersion.V_1_13);
                int variantCount = type.getId(ClientVersion.V_1_13);
                if (whiteCount <= 0 || variantCount <= 0) {
                    continue;
                }
                assertEquals(colorIndex, variantCount - whiteCount,
                        "1.13 id offset of " + name + " does not match legacy data " + colorIndex);
                checked++;
            }
        }
        assertTrue(checked > 100, "expected to check a large part of the color families, got " + checked);
    }

    private static void assertLegacy(String name, int expectedId, int expectedData) {
        ItemType type = ItemTypes.getByName(name);
        assertNotNull(type, "unknown item type " + name);
        assertEquals(expectedId, ItemStackSerialization.getLegacyItemId(type, LEGACY),
                "legacy id of " + name);
        assertEquals(expectedData, ItemStackSerialization.getLegacyItemData(type, LEGACY, -1),
                "legacy data of " + name);
    }

    private static void assertLegacyUnsupported(String name) {
        ItemType type = ItemTypes.getByName(name);
        assertNotNull(type, "unknown item type " + name);
        assertEquals(-1, ItemStackSerialization.getLegacyItemId(type, LEGACY),
                "expected " + name + " to have no pre-1.13 representation");
    }
}
