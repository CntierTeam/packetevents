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

package com.github.retrooper.packetevents.test;

import com.github.retrooper.packetevents.manager.server.ServerVersion;
import com.github.retrooper.packetevents.netty.buffer.ByteBufHelper;
import com.github.retrooper.packetevents.netty.buffer.UnpooledByteBufAllocationHelper;
import com.github.retrooper.packetevents.protocol.component.builtin.item.ItemLore;
import com.github.retrooper.packetevents.protocol.nbt.NBT;
import com.github.retrooper.packetevents.protocol.nbt.NBTCompound;
import com.github.retrooper.packetevents.protocol.nbt.NBTInt;
import com.github.retrooper.packetevents.protocol.nbt.NBTString;
import com.github.retrooper.packetevents.test.base.BaseDummyAPITest;
import com.github.retrooper.packetevents.wrapper.PacketWrapper;
import net.kyori.adventure.text.Component;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class ItemLoreLazyTest extends BaseDummyAPITest {

    private static final ServerVersion READ_VERSION = ServerVersion.V_1_21_6;

    // one plain string line, one compound line carrying a key the component
    // parser never reads; verbatim replay must keep it, re-encoding must drop it
    private static List<NBT> rawLoreWire() {
        NBTCompound marked = new NBTCompound();
        marked.setTag("text", new NBTString("marked line"));
        marked.setTag("pe_replay_probe", new NBTInt(7));
        return Arrays.asList(new NBTString("plain line"), marked);
    }

    private static PacketWrapper<?> wrapper(Object buffer, ServerVersion version) {
        return PacketWrapper.createUniversalPacketWrapper(buffer, version);
    }

    @Test
    public void testRawReplayIsByteIdenticalOnSameVersion() {
        Object wire = UnpooledByteBufAllocationHelper.buffer();
        try {
            wrapper(wire, READ_VERSION).writeList(rawLoreWire(), PacketWrapper::writeNBTRaw);
            byte[] original = ByteBufHelper.copyBytes(wire);

            ByteBufHelper.readerIndex(wire, 0);
            ItemLore lazy = ItemLore.read(wrapper(wire, READ_VERSION));

            Object replay = UnpooledByteBufAllocationHelper.buffer();
            try {
                ItemLore.write(wrapper(replay, READ_VERSION), lazy);
                assertArrayEquals(original, ByteBufHelper.copyBytes(replay),
                        "same-version write must replay the captured NBT verbatim");
            } finally {
                ByteBufHelper.release(replay);
            }
        } finally {
            ByteBufHelper.release(wire);
        }
    }

    @Test
    public void testGetLinesConvertsLazily() {
        Object wire = UnpooledByteBufAllocationHelper.buffer();
        try {
            wrapper(wire, READ_VERSION).writeList(rawLoreWire(), PacketWrapper::writeNBTRaw);
            ByteBufHelper.readerIndex(wire, 0);
            ItemLore lazy = ItemLore.read(wrapper(wire, READ_VERSION));

            List<Component> lines = lazy.getLines();
            assertEquals(2, lines.size());
            assertEquals(Component.text("plain line"), lines.get(0));
            assertEquals(Component.text("marked line"), lines.get(1));

            lazy.addLine(Component.text("added"));
            assertEquals(3, lazy.getLines().size());

            lazy.setLines(Arrays.asList(Component.text("replaced")));
            assertEquals(1, lazy.getLines().size());
        } finally {
            ByteBufHelper.release(wire);
        }
    }

    @Test
    public void testCrossVersionWriteReencodesInsteadOfReplaying() {
        Object wire = UnpooledByteBufAllocationHelper.buffer();
        try {
            wrapper(wire, READ_VERSION).writeList(rawLoreWire(), PacketWrapper::writeNBTRaw);
            ByteBufHelper.readerIndex(wire, 0);
            ItemLore lazy = ItemLore.read(wrapper(wire, READ_VERSION));

            Object legacy = UnpooledByteBufAllocationHelper.buffer();
            try {
                // 1.20.2 lore is a JSON string list, so the write must be re-encoded, not replayed as NBT
                ItemLore.write(wrapper(legacy, ServerVersion.V_1_20_2), lazy);
                String written = new String(ByteBufHelper.copyBytes(legacy), StandardCharsets.UTF_8);
                assertTrue(written.contains("plain line"), "re-encoded lore must contain the text content");
                assertFalse(written.contains("pe_replay_probe"), "raw NBT replay is invalid across versions");
            } finally {
                ByteBufHelper.release(legacy);
            }
        } finally {
            ByteBufHelper.release(wire);
        }
    }

    @Test
    public void testConcurrentAccessKeepsStateConsistent() throws Exception {
        Object wire = UnpooledByteBufAllocationHelper.buffer();
        try {
            wrapper(wire, READ_VERSION).writeList(rawLoreWire(), PacketWrapper::writeNBTRaw);
            ByteBufHelper.readerIndex(wire, 0);
            ItemLore lazy = ItemLore.read(wrapper(wire, READ_VERSION));

            int threads = 8;
            CountDownLatch start = new CountDownLatch(1);
            AtomicInteger errors = new AtomicInteger();
            Thread[] workers = new Thread[threads];
            for (int i = 0; i < threads; i++) {
                workers[i] = new Thread(() -> {
                    try {
                        start.await();
                        Object out = UnpooledByteBufAllocationHelper.buffer();
                        try {
                            for (int j = 0; j < 500; j++) {
                                lazy.getLines();
                                ItemLore.write(wrapper(out, READ_VERSION), lazy);
                                lazy.hashCode();
                            }
                        } finally {
                            ByteBufHelper.release(out);
                        }
                    } catch (Throwable t) {
                        errors.incrementAndGet();
                    }
                });
                workers[i].start();
            }
            start.countDown();
            for (Thread worker : workers) worker.join();

            assertEquals(0, errors.get(), "racing readers/writers must not throw");
            assertEquals(2, lazy.getLines().size());
        } finally {
            ByteBufHelper.release(wire);
        }
    }
}
