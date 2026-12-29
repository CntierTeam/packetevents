/*
 * This file is part of packetevents - https://github.com/retrooper/packetevents
 * Copyright (C) 2024 retrooper and contributors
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

package com.github.retrooper.packetevents.test;

import com.github.retrooper.packetevents.protocol.component.ComponentType;
import com.github.retrooper.packetevents.protocol.component.ComponentTypes;
import com.github.retrooper.packetevents.protocol.component.ComponentValueRef;
import com.github.retrooper.packetevents.protocol.component.PatchableComponentMap;
import com.github.retrooper.packetevents.protocol.component.StaticComponentMap;
import com.github.retrooper.packetevents.protocol.item.type.ItemType;
import com.github.retrooper.packetevents.protocol.item.type.ItemTypes;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import com.github.retrooper.packetevents.test.base.BaseDummyAPITest;
import com.github.retrooper.packetevents.util.mappings.IRegistryHolder;
import net.kyori.adventure.text.Component;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

public class ItemBaseComponentTest extends BaseDummyAPITest {

    @Test
    @DisplayName("Test loading of item component data")
    public void testItemLoading() {
        assertDoesNotThrow(ItemTypes::getRegistry);
    }

    @Test
    @DisplayName("Test loaded item component data")
    public void testItemComponents() {
        StaticComponentMap stoneComponents = ItemTypes.STONE.getComponents(ClientVersion.V_1_20_5);
        assertEquals(64, stoneComponents.get(ComponentTypes.MAX_STACK_SIZE));

        StaticComponentMap oakBoatComponents = ItemTypes.OAK_BOAT.getComponents(ClientVersion.V_1_20_5);
        assertEquals(1, oakBoatComponents.get(ComponentTypes.MAX_STACK_SIZE));

        StaticComponentMap airComponents1205 = ItemTypes.AIR.getComponents(ClientVersion.V_1_20_5);
        StaticComponentMap airComponents1212 = ItemTypes.AIR.getComponents(ClientVersion.V_1_21_2);
        assertNotEquals(airComponents1212, airComponents1205);
        assertNull(airComponents1205.get(ComponentTypes.ITEM_NAME));
        assertEquals(Component.translatable("block.minecraft.air"),
                airComponents1212.get(ComponentTypes.ITEM_NAME));
    }

    @Test
    @DisplayName("Versions without dedicated component files inherit base components")
    public void testInheritedBaseComponents() {
        StaticComponentMap sword264 = ItemTypes.DIAMOND_SWORD.getComponents(ClientVersion.V_26_4);
        StaticComponentMap sword2641 = ItemTypes.DIAMOND_SWORD.getComponents(ClientVersion.V_26_4_1);
        assertEquals(1, sword2641.get(ComponentTypes.MAX_STACK_SIZE));
        assertEquals(1561, sword2641.get(ComponentTypes.MAX_DAMAGE));
        assertSame(sword264, sword2641);

        // Verify backward-fill for pre-1.20.5 versions as well
        assertSame(
                ItemTypes.DIAMOND_SWORD.getComponents(ClientVersion.V_1_20_5),
                ItemTypes.DIAMOND_SWORD.getComponents(ClientVersion.V_1_20_3)
        );

        for (ItemType itemType : ItemTypes.values()) {
            assertSame(
                    itemType.getComponents(ClientVersion.V_26_4),
                    itemType.getComponents(ClientVersion.V_26_4_1),
                    () -> "Expected 26.4.1 to inherit 26.4 base components for " + itemType.getName()
            );
        }
    }

    @Test
    @SuppressWarnings("deprecation")
    public void testPatchMapsKeepSnapshotsReadOnlyAndIndependent() {
        Map<ComponentType<?>, Object> input = new HashMap<>();
        input.put(ComponentTypes.MAX_STACK_SIZE, 64);
        PatchableComponentMap external = new PatchableComponentMap(input);
        StaticComponentMap base = new StaticComponentMap(input);
        input.clear();

        PatchableComponentMap first = new PatchableComponentMap(base);
        PatchableComponentMap second = new PatchableComponentMap(base);
        assertEquals(64, external.get(ComponentTypes.MAX_STACK_SIZE));
        assertThrows(UnsupportedOperationException.class, () -> first.getBase().clear());
        PatchableComponentMap empty = new PatchableComponentMap(StaticComponentMap.EMPTY);
        assertThrows(UnsupportedOperationException.class, () -> empty.getBase().clear());

        first.set(ComponentTypes.MAX_STACK_SIZE, 8);
        assertEquals(8, first.get(ComponentTypes.MAX_STACK_SIZE));
        assertEquals(64, second.get(ComponentTypes.MAX_STACK_SIZE));
        assertEquals(64, base.get(ComponentTypes.MAX_STACK_SIZE));
        second.unset(ComponentTypes.MAX_STACK_SIZE);
        assertNull(second.get(ComponentTypes.MAX_STACK_SIZE));
        assertEquals(8, first.get(ComponentTypes.MAX_STACK_SIZE));
    }

    @Test
    public void testPatchMapsResolveReferencesWithTheirOwnRegistries() {
        IRegistryHolder left = (key, version) -> null;
        IRegistryHolder right = (key, version) -> null;
        ComponentValueRef<Integer> ref = registries -> registries == left ? 1 : 2;
        StaticComponentMap base = StaticComponentMap.builder().set(ComponentTypes.MAX_STACK_SIZE, ref).build();

        PatchableComponentMap first = new PatchableComponentMap(base, left);
        PatchableComponentMap second = new PatchableComponentMap(base, right);
        assertEquals(1, first.get(ComponentTypes.MAX_STACK_SIZE));
        assertEquals(2, second.get(ComponentTypes.MAX_STACK_SIZE));
    }
}
