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

import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.openhab.core.i18n.TimeZoneProvider;
import org.openhab.core.items.GenericItem;
import org.openhab.core.items.GroupItem;
import org.openhab.core.items.Item;
import org.openhab.core.items.ItemRegistry;
import org.openhab.core.items.Metadata;
import org.openhab.core.items.MetadataKey;
import org.openhab.core.items.MetadataRegistry;
import org.openhab.core.library.items.ContactItem;
import org.openhab.core.library.items.DimmerItem;
import org.openhab.core.library.items.NumberItem;
import org.openhab.core.library.items.SwitchItem;
import org.openhab.core.library.types.DecimalType;
import org.openhab.core.library.types.OnOffType;
import org.openhab.core.library.types.OpenClosedType;
import org.openhab.core.library.types.PercentType;
import org.openhab.core.library.types.QuantityType;
import org.openhab.core.semantics.Equipment;
import org.openhab.core.semantics.SemanticTags;
import org.openhab.core.tool.ToolCaller;
import org.openhab.core.tool.ToolContext;
import org.openhab.core.tool.ToolException;
import org.openhab.core.tool.ToolGroupRegistry;
import org.openhab.core.tool.ToolSource;
import org.openhab.core.voice.security.ItemPermission;
import org.openhab.core.voice.security.ItemPermissionResolver;

/**
 * Test class for {@link FindItemsTool}.
 *
 * @author Dan Cunningham - Initial contribution
 */
@NonNullByDefault
public class FindItemsToolTest {

    private static final ToolContext CONTEXT = ToolContext.of(ToolCaller.anonymous(ToolSource.MODEL, null),
            Locale.ENGLISH);
    private final ItemRegistry itemRegistry = mock(ItemRegistry.class);
    private final ItemPermissionResolver itemPermissionResolver = mock(ItemPermissionResolver.class);
    private final MetadataRegistry metadataRegistry = mock(MetadataRegistry.class);
    private final TimeZoneProvider timeZoneProvider = mock(TimeZoneProvider.class);
    private final List<Item> items = new ArrayList<>();

    private @NonNullByDefault({}) FindItemsTool tool;

    @BeforeEach
    public void setUp() {
        when(itemRegistry.getItems()).thenReturn(items);
        when(itemRegistry.get(any())).thenAnswer(invocation -> items.stream()
                .filter(item -> item.getName().equals(invocation.getArgument(0))).findFirst().orElse(null));
        when(itemPermissionResolver.getPermission(any(), any())).thenReturn(ItemPermission.READ_WRITE);
        when(itemPermissionResolver.isAccessible(any(), any())).thenCallRealMethod();
        when(timeZoneProvider.getTimeZone()).thenReturn(ZoneId.systemDefault());

        tool = new FindItemsTool(itemRegistry, itemPermissionResolver, metadataRegistry, timeZoneProvider);
    }

    @Test
    public void getUIDReturnsCorrectId() {
        assertEquals(FindItemsTool.ID, tool.getUID());
    }

    @Test
    public void toolBelongsToTheItems() {
        assertEquals(ToolGroupRegistry.ITEMS, tool.getGroup());
    }

    @Test
    public void itemsMatchingAllTermsComeFirst() throws ToolException {
        add(new GroupItem("Kitchen"), "Kitchen");
        add(new GroupItem("Office"), "Office");
        add(new SwitchItem("Office_Light"), "Light", "Office");
        add(new SwitchItem("Kitchen_Fan"), "Fan", "Kitchen");
        add(new SwitchItem("Kitchen_Light"), "Light", "Kitchen");

        String result = tool.call(Map.of("query", "kitchen light"), CONTEXT);

        assertTrue(result.startsWith("- Kitchen_Light (Switch) \"Light\" in Kitchen"), result);
    }

    @Test
    public void semanticParentsAreSearchedAndShown() throws ToolException {
        add(new GroupItem("Garage"), "Garage");
        add(new GroupItem("Garage_Door"), "Door");
        ContactItem contact = add(new ContactItem("Garage_Door_Contact"), "Contact");
        contact.setState(OpenClosedType.OPEN);
        stubSemanticParent("Garage_Door_Contact", SemanticTags.REL_IS_POINT_OF, "Garage_Door");
        stubSemanticParent("Garage_Door", SemanticTags.REL_HAS_LOCATION, "Garage");

        String result = tool.call(Map.of("query", "garage door"), CONTEXT);

        assertTrue(result.contains("- Garage_Door_Contact (Contact) \"Contact\" in Door, Garage: OPEN"), result);
    }

    @Test
    public void itemsWithoutAccessAreNotReturned() throws ToolException {
        add(new SwitchItem("Alarm_Arm"), "Alarm");
        when(itemPermissionResolver.getPermission(items.getFirst(), CONTEXT.caller()))
                .thenReturn(ItemPermission.NO_ACCESS);

        String result = tool.call(Map.of("query", "alarm"), CONTEXT);

        assertEquals("No Items found matching 'alarm'.", result);
    }

    @Test
    public void parentsWithoutAccessAreNotShownOrSearched() throws ToolException {
        GroupItem room = add(new GroupItem("Secret_Room"), "Secret Room");
        add(new SwitchItem("Desk_Lamp"), "Lamp", "Secret_Room");
        when(itemPermissionResolver.getPermission(room, CONTEXT.caller())).thenReturn(ItemPermission.NO_ACCESS);

        String result = tool.call(Map.of("query", "lamp"), CONTEXT);

        assertTrue(result.startsWith("- Desk_Lamp (Switch) \"Lamp\":"), result);
        assertFalse(result.contains("Secret"), result);
        assertEquals("No Items found matching 'secret'.", tool.call(Map.of("query", "secret"), CONTEXT));
    }

    @Test
    public void readOnlyItemsAreMarked() throws ToolException {
        SwitchItem pump = add(new SwitchItem("Pool_Pump"), "Pool Pump");
        pump.setState(OnOffType.ON);
        when(itemPermissionResolver.getPermission(pump, CONTEXT.caller())).thenReturn(ItemPermission.READ_ONLY);

        String result = tool.call(Map.of("query", "pool"), CONTEXT);

        assertEquals("- Pool_Pump (Switch, read-only) \"Pool Pump\": ON", result);
    }

    @Test
    public void limitCapsResults() throws ToolException {
        for (int i = 1; i <= 4; i++) {
            add(new SwitchItem("Lamp_" + i), "Lamp " + i);
        }

        String result = tool.call(Map.of("query", "lamp", "limit", 2), CONTEXT);

        assertEquals(3, result.lines().count(), result);
        assertTrue(result.endsWith("(2 more, refine the search to narrow down)"), result);
    }

    @Test
    public void missingQueryThrows() {
        assertThrows(ToolException.class, () -> tool.call(Map.of(), CONTEXT));
        assertThrows(ToolException.class, () -> tool.call(Map.of("query", " ? "), CONTEXT));
    }

    @Test
    public void synonymsAreSearched() throws ToolException {
        add(new SwitchItem("Plug_3"), "Plug");
        MetadataKey key = new MetadataKey("synonyms", "Plug_3");
        when(metadataRegistry.get(key)).thenReturn(new Metadata(key, "coffee maker, espresso", null));

        assertTrue(tool.call(Map.of("query", "Coffee"), CONTEXT).startsWith("- Plug_3 "));
    }

    @Test
    public void typosAreTolerated() throws ToolException {
        add(new SwitchItem("Item_1"), "Kitchen Fan");
        add(new SwitchItem("Item_2"), "Bathroom Fan");

        assertTrue(tool.call(Map.of("query", "kichen"), CONTEXT).startsWith("- Item_1 "));
        assertTrue(tool.call(Map.of("query", "batrhoom"), CONTEXT).startsWith("- Item_2 "));
    }

    @Test
    public void similarWordsAreNotReturnedWhenTheWordIsFound() throws ToolException {
        add(new SwitchItem("Item_1"), "Light");
        add(new SwitchItem("Item_2"), "Night Mode");

        assertEquals("- Item_1 (Switch) \"Light\": NULL", tool.call(Map.of("query", "light"), CONTEXT));
    }

    @Test
    public void stateFilterComparesOnOff() throws ToolException {
        add(new DimmerItem("Dimmed"), "Dimmed").setState(new PercentType(40));
        add(new DimmerItem("Dark"), "Dark").setState(PercentType.ZERO);
        add(new SwitchItem("Lit"), "Lit").setState(OnOffType.ON);
        add(new GroupItem("All", new SwitchItem("All")), "All").setState(OnOffType.ON);

        assertEquals(List.of("Dimmed", "Lit"), find(Map.of("state", "on")));
        assertEquals(List.of("Dark"), find(Map.of("state", "OFF")));
        assertEquals(List.of("Dimmed"), find(Map.of("state", "40%")));
        assertEquals(List.of("All"), find(Map.of("state", "ON", "type", "Group")));
    }

    @Test
    public void stateFilterComparesNumbers() throws ToolException {
        add(new NumberItem("Battery_1"), "Battery").setState(new DecimalType(15));
        add(new NumberItem("Battery_2"), "Battery").setState(new QuantityType<>("80 %"));
        add(new NumberItem("Battery_3"), "Battery");
        add(new DimmerItem("Dimmer"), "Dimmer").setState(new PercentType(20));

        assertEquals(List.of("Battery_1"), find(Map.of("state", "<20", "type", "Number")));
        assertEquals(List.of("Battery_1", "Dimmer"), find(Map.of("state", "<= 20%")));
        assertEquals(List.of("Battery_2"), find(Map.of("state", ">20.5")));
        assertEquals(List.of("Battery_3"), find(Map.of("state", "NULL")));
        assertThrows(ToolException.class, () -> tool.call(Map.of("state", "<20 °C"), CONTEXT));
    }

    @Test
    public void tagFilterMatchesTheItemAndItsEquipment() throws ToolException {
        SemanticTags.addTagSet("Test_Equipment", TestEquipment.class);
        SemanticTags.addTagSet("Test_Window", TestWindow.class);
        try {
            add(new GroupItem("Office_Window"), "Window").addTag("Test_Window");
            add(new ContactItem("Office_Contact"), "Contact").setState(OpenClosedType.OPEN);
            stubSemanticParent("Office_Contact", SemanticTags.REL_IS_POINT_OF, "Office_Window");
            add(new ContactItem("Door_Contact"), "Contact").setState(OpenClosedType.OPEN);
            add(new SwitchItem("Tagged"), "Tagged").addTag("Custom");

            assertEquals(List.of("Office_Contact"), find(Map.of("tag", "test_Window", "state", "OPEN")));
            assertEquals(List.of("Office_Contact", "Office_Window"), find(Map.of("tag", "Test_Equipment")));
            assertEquals(List.of("Tagged"), find(Map.of("tag", "custom")));
        } finally {
            SemanticTags.removeTagSet("Test_Equipment", TestEquipment.class);
            SemanticTags.removeTagSet("Test_Window", TestWindow.class);
        }
    }

    @Test
    public void locationFilterMatchesNameOrLabelOfParents() throws ToolException {
        add(new GroupItem("gFirstFloor"), "First Floor");
        add(new GroupItem("gKitchen"), "Kitchen", "gFirstFloor");
        add(new SwitchItem("Kitchen_Fan"), "Fan", "gKitchen");
        add(new SwitchItem("Office_Fan"), "Fan");

        assertEquals(List.of("Kitchen_Fan"), find(Map.of("location", "kitchen", "query", "fan")));
        assertEquals(List.of("Kitchen_Fan", "gKitchen"), find(Map.of("location", "gFirstFloor")));
        assertEquals("No Items found with the given filters.", tool.call(Map.of("location", "Attic"), CONTEXT));
    }

    private List<String> find(Map<String, Object> params) throws ToolException {
        return tool.call(params, CONTEXT).lines().map(line -> line.split(" ")[1]).toList();
    }

    private interface TestEquipment extends Equipment {
    }

    private interface TestWindow extends TestEquipment {
    }

    private <T extends GenericItem> T add(T item, String label, String... groups) {
        item.setLabel(label);
        for (String group : groups) {
            item.addGroupName(group);
        }
        items.add(item);
        return item;
    }

    private void stubSemanticParent(String itemName, String relation, String parent) {
        MetadataKey key = new MetadataKey(SemanticTags.METADATA_NAMESPACE, itemName);
        when(metadataRegistry.get(key)).thenReturn(new Metadata(key, "Point", Map.of(relation, parent)));
    }
}
