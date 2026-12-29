/*
 * Copyright (c) 2010-2026 Contributors to the openHAB project
 *
 * See the NOTICE file(s) distributed with this work for additional
 * information.
 *
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * http://www.eclipse.org/legal/epl-2.0
 *
 * SPDX-License-Identifier: EPL-2.0
 */
package org.openhab.core.tool.standard.internal;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.openhab.core.events.EventPublisher;
import org.openhab.core.items.Item;
import org.openhab.core.items.ItemNotFoundException;
import org.openhab.core.items.ItemRegistry;
import org.openhab.core.library.types.OnOffType;
import org.openhab.core.tool.ToolCaller;
import org.openhab.core.tool.ToolContext;
import org.openhab.core.tool.ToolException;
import org.openhab.core.tool.ToolGroupRegistry;
import org.openhab.core.tool.ToolSource;
import org.openhab.core.tool.UnrecoverableToolException;
import org.openhab.core.voice.security.ItemPermission;
import org.openhab.core.voice.security.ItemPermissionResolver;

/**
 * Test class for {@link ItemCommandTool}.
 *
 * @author Florian Hotze - Initial contribution
 */
@NonNullByDefault
public class ItemCommandToolTest {

    private static final ToolContext CONTEXT = ToolContext.of(ToolCaller.anonymous(ToolSource.MODEL, null),
            Locale.ENGLISH);
    private static final String ITEM_NAME = "TestItem";

    private final ItemRegistry itemRegistry = mock(ItemRegistry.class);
    private final ItemPermissionResolver itemPermissionResolver = mock(ItemPermissionResolver.class);
    private final EventPublisher eventPublisher = mock(EventPublisher.class);
    private final Item item = mock(Item.class);

    private @NonNullByDefault({}) ItemCommandTool tool;

    @BeforeEach
    public void setUp() throws ItemNotFoundException {
        when(itemRegistry.getItem(ITEM_NAME)).thenReturn(item);
        when(item.getName()).thenReturn(ITEM_NAME);
        when(item.getAcceptedCommandTypes()).thenReturn(List.of(OnOffType.class));
        when(itemPermissionResolver.getPermission(item, CONTEXT.caller())).thenReturn(ItemPermission.READ_WRITE);

        tool = new ItemCommandTool(itemRegistry, itemPermissionResolver, eventPublisher);
    }

    @Test
    public void getUIDReturnsCorrectId() {
        assertEquals(ItemCommandTool.ID, tool.getUID());
    }

    @Test
    public void toolBelongsToTheItems() {
        assertEquals(ToolGroupRegistry.ITEMS, tool.getGroup());
    }

    @Test
    public void callSendsCommand() throws ToolException {
        String result = tool.call(Map.of("itemName", ITEM_NAME, "command", "ON"), CONTEXT);
        assertTrue(result.contains("Successfully sent command 'ON' to item 'TestItem'"));
        verify(eventPublisher).post(any());
    }

    @Test
    public void callThrowsLTEOnItemNotFound() throws ItemNotFoundException {
        when(itemRegistry.getItem("UnknownItem")).thenThrow(new ItemNotFoundException("UnknownItem"));
        ToolException exception = assertThrows(ToolException.class,
                () -> tool.call(Map.of("itemName", "UnknownItem", "command", "ON"), CONTEXT));
        String message = exception.getMessage();
        assertNotNull(message);
        assertTrue(message.contains("Item not found: UnknownItem"));
        verify(eventPublisher, never()).post(any());
    }

    @Test
    public void callThrowsLTEOnNotAccessible() {
        when(itemPermissionResolver.getPermission(item, CONTEXT.caller())).thenReturn(ItemPermission.NO_ACCESS);
        ToolException exception = assertThrows(ToolException.class,
                () -> tool.call(Map.of("itemName", ITEM_NAME, "command", "ON"), CONTEXT));
        String message = exception.getMessage();
        assertNotNull(message);
        assertTrue(message.contains("Item not found: TestItem"));
        verify(eventPublisher, never()).post(any());
    }

    @Test
    public void callThrowsLTEOnReadOnly() {
        when(itemPermissionResolver.getPermission(item, CONTEXT.caller())).thenReturn(ItemPermission.READ_ONLY);
        UnrecoverableToolException exception = assertThrows(UnrecoverableToolException.class,
                () -> tool.call(Map.of("itemName", ITEM_NAME, "command", "ON"), CONTEXT));
        String message = exception.getMessage();
        assertNotNull(message);
        assertTrue(message.contains("Item is read-only: TestItem"));
        verify(eventPublisher, never()).post(any());
    }

    @Test
    public void callThrowsLTEOnInvalidCommand() {
        ToolException exception = assertThrows(ToolException.class,
                () -> tool.call(Map.of("itemName", ITEM_NAME, "command", "INVALID"), CONTEXT));
        String message = exception.getMessage();
        assertNotNull(message);
        assertTrue(message.contains("Failed to parse command 'INVALID' for item 'TestItem'"));
        verify(eventPublisher, never()).post(any());
    }

    @Test
    public void callThrowsLTEOnMissingParams() {
        assertThrows(ToolException.class, () -> tool.call(Map.of(), CONTEXT));
    }

    @Test
    public void callSendsCommandWithDotPrefixedItem() throws ToolException {
        String result = tool.call(Map.of("itemName", "......" + ITEM_NAME, "command", "ON"), CONTEXT);
        assertTrue(result.contains("Successfully sent command 'ON' to item 'TestItem'"));
        verify(eventPublisher).post(any());
    }
}
