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

package com.github.retrooper.packetevents.protocol.component.builtin.item;

import com.github.retrooper.packetevents.manager.server.ServerVersion;
import com.github.retrooper.packetevents.protocol.nbt.NBT;
import com.github.retrooper.packetevents.util.adventure.AdventureSerializer;
import com.github.retrooper.packetevents.wrapper.PacketWrapper;
import net.kyori.adventure.text.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReferenceFieldUpdater;

public class ItemLore {

    public static final ItemLore EMPTY = new ItemLore(Collections.emptyList());

    // readers never lock: state is an immutable object swapped in one volatile write
    private static final AtomicReferenceFieldUpdater<ItemLore, LoreState> STATE =
            AtomicReferenceFieldUpdater.newUpdater(ItemLore.class, LoreState.class, "state");

    private volatile LoreState state;

    public ItemLore(List<Component> lines) {
        this.state = new ParsedLines(lines);
    }

    private ItemLore() {
    }

    public static ItemLore read(PacketWrapper<?> wrapper) {
        // lore component data travels as NBT from 1.20.3 on; keep it unparsed for pass-through packets
        if (wrapper.getServerVersion().isNewerThanOrEquals(ServerVersion.V_1_20_3)) {
            ItemLore lore = new ItemLore();
            lore.state = new RawLines(wrapper.readList(PacketWrapper::readNBTRaw), wrapper.getSerializers());
            return lore;
        }
        return new ItemLore(wrapper.readList(PacketWrapper::readComponent));
    }

    public static void write(PacketWrapper<?> wrapper, ItemLore lore) {
        LoreState current = lore.state; // capture once, never re-read fields afterwards
        if (current instanceof ParsedLines) {
            wrapper.writeList(((ParsedLines) current).lines, PacketWrapper::writeComponent);
            return;
        }
        RawLines raw = (RawLines) current;
        if (raw.serializer == wrapper.getSerializers()) {
            // same protocol version: replay the captured NBT verbatim, no component parse
            wrapper.writeList(raw.lines, PacketWrapper::writeNBTRaw);
            return;
        }
        // other target version: the raw NBT is not valid there, re-encode instead
        wrapper.writeList(lore.getLines(), PacketWrapper::writeComponent);
    }

    private List<Component> parsedLines() {
        LoreState current = this.state;
        if (current instanceof ParsedLines) {
            return ((ParsedLines) current).lines;
        }
        RawLines raw = (RawLines) current;
        List<Component> converted = new ArrayList<>(raw.lines.size());
        for (NBT nbt : raw.lines) {
            converted.add(raw.serializer.fromNbtTag(nbt));
        }
        ParsedLines parsedState = new ParsedLines(converted);
        if (STATE.compareAndSet(this, raw, parsedState)) {
            return converted;
        }
        // a concurrent conversion or setLines published first; its value is identical or newer
        return ((ParsedLines) this.state).lines;
    }

    public void addLine(Component line) {
        parsedLines().add(line);
    }

    public List<Component> getLines() {
        return parsedLines();
    }

    public void setLines(List<Component> lines) {
        this.state = new ParsedLines(lines);
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) return true;
        if (!(obj instanceof ItemLore)) return false;
        ItemLore itemLore = (ItemLore) obj;
        return getLines().equals(itemLore.getLines());
    }

    @Override
    public int hashCode() {
        return Objects.hash(getLines());
    }

    @Override
    public String toString() {
        return "ItemLore{lines=" + getLines() + '}';
    }

    private interface LoreState {
    }

    // as-read component NBT; parsed lazily on first content access
    private static final class RawLines implements LoreState {
        final List<NBT> lines;
        final AdventureSerializer serializer; // version-scoped instance, so identity marks the read version

        RawLines(List<NBT> lines, AdventureSerializer serializer) {
            this.lines = lines;
            this.serializer = serializer;
        }
    }

    private static final class ParsedLines implements LoreState {
        final List<Component> lines;

        ParsedLines(List<Component> lines) {
            this.lines = lines;
        }
    }
}
