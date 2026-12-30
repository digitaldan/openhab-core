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
import static org.mockito.Mockito.*;

import java.time.ZoneId;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.openhab.core.i18n.TimeZoneProvider;
import org.openhab.core.items.GroupItem;
import org.openhab.core.items.Item;
import org.openhab.core.items.ItemNotFoundException;
import org.openhab.core.items.ItemRegistry;
import org.openhab.core.library.types.OnOffType;
import org.openhab.core.library.types.QuantityType;
import org.openhab.core.library.types.StringType;
import org.openhab.core.tool.ToolCaller;
import org.openhab.core.tool.ToolContext;
import org.openhab.core.tool.ToolException;
import org.openhab.core.tool.ToolGroupRegistry;
import org.openhab.core.tool.ToolInput;
import org.openhab.core.tool.ToolSource;
import org.openhab.core.tool.UnrecoverableToolException;
import org.openhab.core.types.State;
import org.openhab.core.types.StateDescription;
import org.openhab.core.types.UnDefType;
import org.openhab.core.voice.security.ItemPermission;
import org.openhab.core.voice.security.ItemPermissionResolver;

/**
 * Test class for {@link ItemStateTool}.
 *
 * @author Florian Hotze - Initial contribution
 */
@NonNullByDefault
public class ItemStateToolTest {
    private static final ToolContext CONTEXT = ToolContext.of(ToolCaller.anonymous(ToolSource.MODEL, null),
            Locale.ENGLISH);
    private static final String ITEM_NAME = "TestItem";
    private static final String OTHER_ITEM_NAME = "OtherItem";
    private static final String GROUP_NAME = "TestGroup";

    private final ItemRegistry itemRegistry = mock(ItemRegistry.class);
    private final ItemPermissionResolver itemPermissionResolver = mock(ItemPermissionResolver.class);
    private final TimeZoneProvider timeZoneProvider = mock(TimeZoneProvider.class);
    private final Item item = mock(Item.class);
    private final Item otherItem = mock(Item.class);
    private final GroupItem group = new GroupItem(GROUP_NAME);

    private @NonNullByDefault({}) ItemStateTool tool;

    @BeforeEach
    public void setUp() throws ItemNotFoundException {
        when(itemRegistry.getItem(anyString())).thenAnswer(invocation -> {
            throw new ItemNotFoundException(invocation.getArgument(0));
        });
        when(itemPermissionResolver.isAccessible(any(), any())).thenCallRealMethod();
        registerItem(item, ITEM_NAME, OnOffType.ON);
        registerItem(otherItem, OTHER_ITEM_NAME, OnOffType.OFF);
        doReturn(group).when(itemRegistry).getItem(GROUP_NAME);
        when(itemPermissionResolver.getPermission(group, CONTEXT.caller())).thenReturn(ItemPermission.READ_ONLY);
        when(timeZoneProvider.getTimeZone()).thenReturn(ZoneId.systemDefault());

        tool = new ItemStateTool(itemRegistry, itemPermissionResolver, timeZoneProvider);
    }

    private void registerItem(Item item, String name, State state) throws ItemNotFoundException {
        when(item.getName()).thenReturn(name);
        when(item.getState()).thenReturn(state);
        doReturn(item).when(itemRegistry).getItem(name);
        when(itemPermissionResolver.getPermission(item, CONTEXT.caller())).thenReturn(ItemPermission.READ_ONLY);
    }

    private void setStatePattern(Item item, String pattern) {
        StateDescription stateDescription = mock(StateDescription.class);
        when(stateDescription.getPattern()).thenReturn(pattern);
        when(stateDescription.getOptions()).thenReturn(List.of());
        when(item.getStateDescription(Locale.ENGLISH)).thenReturn(stateDescription);
    }

    /**
     * Calls the tool and returns the result lines sorted, for tests that do not depend on the order of the Items.
     */
    private List<String> callAndGetLines(Map<String, Object> params) throws ToolException {
        return tool.call(params, CONTEXT).lines().sorted().toList();
    }

    private void assertCallThrows(String expectedMessage, Map<String, Object> params) {
        ToolException exception = assertThrows(ToolException.class, () -> tool.call(params, CONTEXT));
        String message = exception.getMessage();
        assertNotNull(message);
        assertTrue(message.contains(expectedMessage), message);
    }

    @Test
    public void getUIDReturnsCorrectId() {
        assertEquals(ItemStateTool.ID, tool.getUID());
    }

    @Test
    public void toolBelongsToTheItems() {
        assertEquals(ToolGroupRegistry.ITEMS, tool.getGroup());
    }

    @Test
    public void inputsAreOptional() {
        assertEquals(Set.of("itemNames", "groupName", "stateFilter"), tool.getInputs(Locale.ENGLISH).stream()
                .filter(input -> !input.required()).map(ToolInput::name).collect(Collectors.toSet()));
    }

    @Test
    public void callReturnsStateWhenNoDisplayState() throws ToolException {
        assertEquals("ON", tool.call(Map.of("itemNames", ITEM_NAME), CONTEXT));
    }

    @Test
    public void callReturnsStateWhenDisplayStateSameAsRaw() throws ToolException {
        setStatePattern(item, "%s");
        assertEquals("ON", tool.call(Map.of("itemNames", ITEM_NAME), CONTEXT));
    }

    @Test
    public void callReturnsDisplayAndRawStateWhenDisplayStateAvailableAndDifferent() throws ToolException {
        setStatePattern(item, "%s Test");
        assertEquals("ON Test (ON)", tool.call(Map.of("itemNames", ITEM_NAME), CONTEXT));
    }

    @Test
    public void callReturnsItemNameForSingleGroupMember() throws ToolException {
        group.addMember(item);
        assertEquals("TestItem: ON\n", tool.call(Map.of("groupName", GROUP_NAME), CONTEXT));
    }

    @Test
    public void callReturnsItemNameWhenFilterLeavesOneOfMultipleItems() throws ToolException {
        assertEquals("TestItem: ON\n",
                tool.call(Map.of("itemNames", ITEM_NAME + "," + OTHER_ITEM_NAME, "stateFilter", "ON"), CONTEXT));
    }

    @Test
    public void callReturnsStatesOfMultipleItems() throws ToolException {
        assertEquals(List.of("OtherItem: OFF", "TestItem: ON"),
                callAndGetLines(Map.of("itemNames", ITEM_NAME + "," + OTHER_ITEM_NAME)));
    }

    @Test
    public void callRetainsOrderOfItemNames() throws ToolException {
        // check both directions, as one of them could match an arbitrary but stable order by coincidence
        assertEquals(List.of("TestItem: ON", "OtherItem: OFF"),
                tool.call(Map.of("itemNames", ITEM_NAME + "," + OTHER_ITEM_NAME), CONTEXT).lines().toList());
        assertEquals(List.of("OtherItem: OFF", "TestItem: ON"),
                tool.call(Map.of("itemNames", OTHER_ITEM_NAME + "," + ITEM_NAME), CONTEXT).lines().toList());
    }

    @Test
    public void callEscapesLineBreaksInStatesOfMultipleItems() throws ToolException {
        when(item.getState()).thenReturn(new StringType("a\nSecretItem: ON\r\nb"));
        assertEquals("TestItem: a\\nSecretItem: ON\\nb\nOtherItem: OFF\n",
                tool.call(Map.of("itemNames", ITEM_NAME + "," + OTHER_ITEM_NAME), CONTEXT));

        group.addMember(item);
        assertEquals("TestItem: a\\nSecretItem: ON\\nb\n", tool.call(Map.of("groupName", GROUP_NAME), CONTEXT));
    }

    @Test
    public void callReturnsMultiLineStateOfSingleItemUnchanged() throws ToolException {
        when(item.getState()).thenReturn(new StringType("a\nb"));
        assertEquals("a\nb", tool.call(Map.of("itemNames", ITEM_NAME), CONTEXT));
    }

    @Test
    public void callIgnoresWhitespaceAroundItemNames() throws ToolException {
        assertEquals(List.of("OtherItem: OFF", "TestItem: ON"),
                callAndGetLines(Map.of("itemNames", " " + ITEM_NAME + " ,\n" + OTHER_ITEM_NAME + " ")));
    }

    @Test
    public void callReturnsDuplicateItemNamesOnce() throws ToolException {
        assertEquals("ON", tool.call(Map.of("itemNames", ITEM_NAME + ", " + ITEM_NAME), CONTEXT));
        assertEquals("ON", tool.call(Map.of("itemNames", ITEM_NAME + ", .." + ITEM_NAME), CONTEXT));
    }

    @Test
    public void callReturnsStatesWithDotPrefixedItems() throws ToolException {
        assertEquals(List.of("OtherItem: OFF", "TestItem: ON"),
                callAndGetLines(Map.of("itemNames", "......" + ITEM_NAME + ", .." + OTHER_ITEM_NAME)));
    }

    @Test
    public void callThrowsLTEOnItemNotFound() {
        assertCallThrows("Item not found: UnknownItem", Map.of("itemNames", "UnknownItem"));
    }

    @Test
    public void callThrowsLTEOnNotAccessible() {
        when(itemPermissionResolver.getPermission(item, CONTEXT.caller())).thenReturn(ItemPermission.NO_ACCESS);
        assertCallThrows("Item not found: TestItem", Map.of("itemNames", ITEM_NAME));
    }

    @Test
    public void callThrowsLTEIfOneOfMultipleItemsIsNotFound() {
        assertCallThrows("Item not found: UnknownItem", Map.of("itemNames", ITEM_NAME + ",UnknownItem"));
    }

    @Test
    public void callThrowsLTEIfOneOfMultipleItemsIsNotAccessible() {
        when(itemPermissionResolver.getPermission(otherItem, CONTEXT.caller())).thenReturn(ItemPermission.NO_ACCESS);
        assertCallThrows("Item not found: OtherItem", Map.of("itemNames", ITEM_NAME + "," + OTHER_ITEM_NAME));
    }

    @Test
    public void callThrowsLTEOnMissingParams() {
        assertCallThrows("must be specified", Map.of());
        assertCallThrows("must be specified", Map.of("stateFilter", "ON"));
    }

    @Test
    public void callThrowsLTEOnNonStringParams() {
        assertCallThrows("must be specified", Map.of("itemNames", 123));
        assertCallThrows("must be specified", Map.of("groupName", 123));
    }

    @Test
    public void callThrowsLTEOnBothItemNamesAndGroupName() {
        assertCallThrows("not both", Map.of("itemNames", ITEM_NAME, "groupName", GROUP_NAME));
    }

    @Test
    public void callReturnsStatesOfGroupMembers() throws ToolException {
        group.addMember(item);
        group.addMember(otherItem);
        assertEquals(List.of("OtherItem: OFF", "TestItem: ON"), callAndGetLines(Map.of("groupName", GROUP_NAME)));
    }

    @Test
    public void callReturnsOnlyDirectMembersOfGroup() throws ToolException {
        GroupItem nestedGroup = new GroupItem("NestedGroup");
        when(itemPermissionResolver.getPermission(nestedGroup, CONTEXT.caller())).thenReturn(ItemPermission.READ_ONLY);
        nestedGroup.addMember(otherItem);
        group.addMember(item);
        group.addMember(nestedGroup);
        assertEquals(List.of("NestedGroup: NULL", "TestItem: ON"), callAndGetLines(Map.of("groupName", GROUP_NAME)));
    }

    @Test
    public void callOmitsInaccessibleGroupMembers() throws ToolException {
        when(itemPermissionResolver.getPermission(otherItem, CONTEXT.caller())).thenReturn(ItemPermission.NO_ACCESS);
        group.addMember(item);
        group.addMember(otherItem);
        assertEquals(List.of("TestItem: ON"), callAndGetLines(Map.of("groupName", GROUP_NAME)));
    }

    @Test
    public void callReturnsStatesWithDotPrefixedGroup() throws ToolException {
        group.addMember(item);
        assertEquals(List.of("TestItem: ON"), callAndGetLines(Map.of("groupName", ".." + GROUP_NAME)));
    }

    @Test
    public void callThrowsLTEOnGroupWithoutAccessibleMembers() {
        assertCallThrows("No items found", Map.of("groupName", GROUP_NAME));

        when(itemPermissionResolver.getPermission(item, CONTEXT.caller())).thenReturn(ItemPermission.NO_ACCESS);
        group.addMember(item);
        assertCallThrows("No items found", Map.of("groupName", GROUP_NAME));
    }

    @Test
    public void callThrowsLTEOnGroupNotFound() {
        assertCallThrows("Item not found: UnknownGroup", Map.of("groupName", "UnknownGroup"));
    }

    @Test
    public void callThrowsLTEOnInaccessibleGroupEvenIfMembersAreAccessible() {
        when(itemPermissionResolver.getPermission(group, CONTEXT.caller())).thenReturn(ItemPermission.NO_ACCESS);
        group.addMember(item);
        assertCallThrows("Item not found: TestGroup", Map.of("groupName", GROUP_NAME));
    }

    @Test
    public void callThrowsRecoverableLTEWhenGroupNameIsNotAGroup() {
        ToolException exception = assertThrows(ToolException.class,
                () -> tool.call(Map.of("groupName", ITEM_NAME), CONTEXT));
        assertFalse(exception instanceof UnrecoverableToolException);
    }

    @Test
    public void callFiltersItemsByState() throws ToolException {
        assertEquals(List.of("TestItem: ON"),
                callAndGetLines(Map.of("itemNames", ITEM_NAME + "," + OTHER_ITEM_NAME, "stateFilter", "ON")));
    }

    @Test
    public void callFiltersGroupMembersByState() throws ToolException {
        group.addMember(item);
        group.addMember(otherItem);
        assertEquals(List.of("OtherItem: OFF"), callAndGetLines(Map.of("groupName", GROUP_NAME, "stateFilter", "OFF")));
    }

    @Test
    public void callFiltersByRawStateInsteadOfDisplayState() throws ToolException {
        setStatePattern(item, "%s Test");
        assertEquals("ON Test (ON)", tool.call(Map.of("itemNames", ITEM_NAME, "stateFilter", "ON"), CONTEXT));
        assertEquals("", tool.call(Map.of("itemNames", ITEM_NAME, "stateFilter", "ON Test"), CONTEXT));
    }

    @Test
    public void callFiltersByFullStateIncludingUnit() throws ToolException {
        when(item.getState()).thenReturn(new QuantityType<>("21.5 °C"));
        when(otherItem.getState()).thenReturn(new QuantityType<>("21.5 °F"));
        assertEquals(List.of("TestItem: 21.5 °C"),
                callAndGetLines(Map.of("itemNames", ITEM_NAME + "," + OTHER_ITEM_NAME, "stateFilter", "21.5 °C")));
    }

    @Test
    public void callFiltersByUndefinedState() throws ToolException {
        when(otherItem.getState()).thenReturn(UnDefType.NULL);
        assertEquals(List.of("OtherItem: NULL"),
                callAndGetLines(Map.of("itemNames", ITEM_NAME + "," + OTHER_ITEM_NAME, "stateFilter", "NULL")));
    }

    @Test
    public void callReturnsTheStateThatMatchedTheFilterWhenStateChangesConcurrently() throws ToolException {
        when(item.getState()).thenReturn(OnOffType.ON, OnOffType.OFF);
        assertEquals("ON", tool.call(Map.of("itemNames", ITEM_NAME, "stateFilter", "ON"), CONTEXT));
    }
}
