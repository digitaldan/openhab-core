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
package org.openhab.core.automation.integration.test;

import static org.hamcrest.CoreMatchers.*;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.openhab.core.automation.Action;
import org.openhab.core.automation.Condition;
import org.openhab.core.automation.ManagedRuleProvider;
import org.openhab.core.automation.Module;
import org.openhab.core.automation.Rule;
import org.openhab.core.automation.Rule.TemplateState;
import org.openhab.core.automation.RuleManager;
import org.openhab.core.automation.RuleProvider;
import org.openhab.core.automation.RuleRegistry;
import org.openhab.core.automation.RuleRunResult;
import org.openhab.core.automation.RuleRunResult.Outcome;
import org.openhab.core.automation.RuleStatus;
import org.openhab.core.automation.RuleToolCall;
import org.openhab.core.automation.Trigger;
import org.openhab.core.automation.Visibility;
import org.openhab.core.automation.events.RuleAddedEvent;
import org.openhab.core.automation.events.RuleRemovedEvent;
import org.openhab.core.automation.events.RuleStatusInfoEvent;
import org.openhab.core.automation.events.RuleUpdatedEvent;
import org.openhab.core.automation.handler.ActionFailedException;
import org.openhab.core.automation.handler.BaseActionModuleHandler;
import org.openhab.core.automation.handler.ModuleHandler;
import org.openhab.core.automation.handler.ModuleHandlerFactory;
import org.openhab.core.automation.internal.RuleEngineImpl;
import org.openhab.core.automation.internal.module.factory.CoreModuleHandlerFactory;
import org.openhab.core.automation.template.RuleTemplate;
import org.openhab.core.automation.template.RuleTemplateProvider;
import org.openhab.core.automation.template.Template;
import org.openhab.core.automation.template.TemplateRegistry;
import org.openhab.core.automation.type.ActionType;
import org.openhab.core.automation.type.ModuleType;
import org.openhab.core.automation.type.ModuleTypeProvider;
import org.openhab.core.automation.type.ModuleTypeRegistry;
import org.openhab.core.automation.type.TriggerType;
import org.openhab.core.automation.util.ModuleBuilder;
import org.openhab.core.automation.util.RuleBuilder;
import org.openhab.core.common.registry.ProviderChangeListener;
import org.openhab.core.config.core.ConfigDescriptionParameter;
import org.openhab.core.config.core.ConfigDescriptionParameterBuilder;
import org.openhab.core.config.core.Configuration;
import org.openhab.core.events.Event;
import org.openhab.core.events.EventPublisher;
import org.openhab.core.events.EventSubscriber;
import org.openhab.core.i18n.TimeZoneProvider;
import org.openhab.core.items.Item;
import org.openhab.core.items.ItemNotFoundException;
import org.openhab.core.items.ItemProvider;
import org.openhab.core.items.ItemRegistry;
import org.openhab.core.items.events.ItemCommandEvent;
import org.openhab.core.items.events.ItemEventFactory;
import org.openhab.core.library.items.SwitchItem;
import org.openhab.core.library.types.OnOffType;
import org.openhab.core.service.ReadyMarker;
import org.openhab.core.service.StartLevelService;
import org.openhab.core.storage.StorageService;
import org.openhab.core.test.java.JavaOSGiTest;
import org.openhab.core.thing.ThingRegistry;
import org.openhab.core.tool.Tool;
import org.openhab.core.tool.ToolCaller;
import org.openhab.core.tool.ToolContext;
import org.openhab.core.tool.ToolExecutor;
import org.openhab.core.tool.ToolRegistry;
import org.openhab.core.tool.ToolSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * This tests the RuleEngineImpl.
 *
 * @author Benedikt Niehues - Initial contribution
 * @author Marin Mitev - various fixes and extracted JSON parser test to separate file
 */
@NonNullByDefault
public class AutomationIntegrationTest extends JavaOSGiTest {

    private static final String RESULT_ACTION_TYPE = "test.ResultAction";
    private static final ToolContext TOOL_CONTEXT = ToolContext.of(ToolCaller.anonymous(ToolSource.MODEL, null), null);

    private final Logger logger = LoggerFactory.getLogger(AutomationIntegrationTest.class);
    private @Nullable EventPublisher eventPublisher;
    private @Nullable ThingRegistry thingRegistry;
    private @Nullable ItemRegistry itemRegistry;
    private @NonNullByDefault({}) StartLevelService startLevelService;
    private @NonNullByDefault({}) RuleRegistry ruleRegistry;
    private @NonNullByDefault({}) RuleManager ruleEngine;
    private @Nullable ManagedRuleProvider managedRuleProvider;
    private @Nullable ModuleTypeRegistry moduleTypeRegistry;
    private @Nullable TemplateRegistry<RuleTemplate> templateRegistry;

    private @Nullable Event ruleEvent;
    private @Nullable Event itemEvent;

    private final List<String> ranActions = new CopyOnWriteArrayList<>();
    private volatile CountDownLatch release = new CountDownLatch(0);

    @BeforeEach
    public void before() {
        logger.info("@Before.begin");

        eventPublisher = getService(EventPublisher.class);
        thingRegistry = getService(ThingRegistry.class);
        itemRegistry = getService(ItemRegistry.class);
        startLevelService = mock(StartLevelService.class);
        when(startLevelService.getStartLevel()).thenReturn(100);
        registerService(startLevelService, StartLevelService.class.getName());

        CoreModuleHandlerFactory coreModuleHandlerFactory = new CoreModuleHandlerFactory(getBundleContext(),
                Objects.requireNonNull(eventPublisher), Objects.requireNonNull(thingRegistry),
                Objects.requireNonNull(itemRegistry), mock(TimeZoneProvider.class), startLevelService);
        mock(CoreModuleHandlerFactory.class);
        registerService(coreModuleHandlerFactory);

        ItemProvider itemProvider = new ItemProvider() {
            @Override
            public void addProviderChangeListener(ProviderChangeListener<Item> listener) {
            }

            @Override
            public Collection<Item> getAll() {
                Set<Item> items = new HashSet<>();
                items.add(new SwitchItem("myMotionItem"));
                items.add(new SwitchItem("myPresenceItem"));
                items.add(new SwitchItem("myLampItem"));
                items.add(new SwitchItem("myMotionItem2"));
                items.add(new SwitchItem("myPresenceItem2"));
                items.add(new SwitchItem("myLampItem2"));
                items.add(new SwitchItem("myMotionItem3"));
                items.add(new SwitchItem("templ_MotionItem"));
                items.add(new SwitchItem("templ_LampItem"));
                items.add(new SwitchItem("myMotionItem3"));
                items.add(new SwitchItem("myPresenceItem3"));
                items.add(new SwitchItem("myLampItem3"));
                items.add(new SwitchItem("myMotionItem4"));
                items.add(new SwitchItem("myPresenceItem4"));
                items.add(new SwitchItem("myLampItem4"));
                items.add(new SwitchItem("myMotionItem5"));
                items.add(new SwitchItem("myPresenceItem5"));
                items.add(new SwitchItem("myLampItem5"));
                items.add(new SwitchItem("xtempl_MotionItem"));
                items.add(new SwitchItem("xtempl_LampItem"));
                return items;
            }

            @Override
            public void removeProviderChangeListener(ProviderChangeListener<Item> listener) {
            }
        };

        int expectedItemCount = itemProvider.getAll().size();
        registerService(itemProvider);
        registerVolatileStorageService();

        waitForAssert(() -> {
            ItemRegistry registry = getService(ItemRegistry.class);
            assertThat(registry.getAll(), hasSize(greaterThanOrEqualTo(expectedItemCount)));
        }, 5000, 100);

        StorageService storageService = getService(StorageService.class);
        ruleRegistry = getService(RuleRegistry.class);
        ruleEngine = getService(RuleManager.class);
        managedRuleProvider = getService(ManagedRuleProvider.class);
        moduleTypeRegistry = getService(ModuleTypeRegistry.class);
        templateRegistry = getService(TemplateRegistry.class);
        waitForAssert(() -> {
            assertThat(eventPublisher, is(notNullValue()));
            assertThat(storageService, is(notNullValue()));
            assertThat(itemRegistry, is(notNullValue()));
            assertThat(ruleRegistry, is(notNullValue()));
            assertThat(ruleEngine, is(notNullValue()));
            assertThat(moduleTypeRegistry, is(notNullValue()));
            assertThat(templateRegistry, is(notNullValue()));
            assertThat(managedRuleProvider, is(notNullValue()));
        }, 9000, 1000);

        // start rule engine
        ((RuleEngineImpl) ruleEngine).onReadyMarkerAdded(new ReadyMarker("", ""));

        waitForAssert(() -> {
            assertThat(((RuleEngineImpl) ruleEngine).isStarted(), is(true));
        }, 5000, 1000);

        logger.info("@Before.finish");
    }

    @AfterEach
    public void after() {
        logger.info("@After");
    }

    @Override
    protected void registerVolatileStorageService() {
        registerService(AutomationIntegrationJsonTest.VOLATILE_STORAGE_SERVICE);
    }

    @Test
    public void assertThatARuleCanBeAddedUpdatedAndRemovedByTheApi() {
        logger.info("assert that a rule can be added, updated and removed by the api");

        EventSubscriber ruleEventHandler = new EventSubscriber() {
            @Override
            public Set<String> getSubscribedEventTypes() {
                return Set.of(RuleAddedEvent.TYPE, RuleRemovedEvent.TYPE, RuleUpdatedEvent.TYPE);
            }

            @Override
            public void receive(Event e) {
                logger.info("RuleEvent: {}", e.getTopic());
                ruleEvent = e;
            }
        };
        registerService(ruleEventHandler);

        // ADD
        Rule rule = createSimpleRule();
        ruleRegistry.add(rule);
        waitForAssert(() -> {
            assertThat(ruleEvent, is(notNullValue()));
            assertThat(ruleEvent, is(instanceOf(RuleAddedEvent.class)));
            RuleAddedEvent ruleAddedEvent = (RuleAddedEvent) ruleEvent;
            assertThat(ruleAddedEvent.getRule().uid, is(rule.getUID()));
        }, 5000, 500);
        Rule ruleAdded = ruleRegistry.get(rule.getUID());
        assertThat(ruleAdded, is(notNullValue()));
        assertThat(ruleEngine.getStatusInfo(rule.getUID()).getStatus(), is(RuleStatus.IDLE));

        // UPDATE
        ruleEvent = null;
        if (ruleAdded == null) {
            throw new AssertionError("ruleAdded is null");
        }
        Rule updatedRule = RuleBuilder.create(ruleAdded).withDescription("TestDescription").build();
        Rule oldRule = ruleRegistry.update(updatedRule);
        waitForAssert(() -> {
            assertThat(ruleEvent, is(notNullValue()));
            assertThat(ruleEvent, is(instanceOf(RuleUpdatedEvent.class)));
            RuleUpdatedEvent ruEvent = (RuleUpdatedEvent) ruleEvent;
            assertThat(ruEvent.getRule().uid, is(rule.getUID()));
            assertThat(ruEvent.getOldRule().uid, is(rule.getUID()));
            assertThat(ruEvent.getRule().description, is("TestDescription"));
            assertThat(ruEvent.getOldRule().description, is(nullValue()));
        });
        assertThat(oldRule, is(notNullValue()));
        assertThat(oldRule, is(rule));

        // REMOVE
        ruleEvent = null;
        Rule removed = ruleRegistry.remove(rule.getUID());
        waitForAssert(() -> {
            assertThat(ruleEvent, is(notNullValue()));
            assertThat(ruleEvent, is(instanceOf(RuleRemovedEvent.class)));
            RuleRemovedEvent reEvent = (RuleRemovedEvent) ruleEvent;
            assertThat(reEvent.getRule().uid, is(removed.getUID()));
        });
        assertThat(removed, is(notNullValue()));
        assertThat(removed, is(ruleAdded));
        assertThat(ruleRegistry.get(removed.getUID()), is(nullValue()));
    }

    @Test
    public void assertThatARuleWithConnectionsIsExecuted() {
        logger.info("assert that a rule with connections is executed");
        Map<String, Object> params = new HashMap<>();
        params.put("topic", "openhab/items/myMotionItem3/*");
        params.put("types", "ItemStateEvent");
        Configuration triggerConfig = new Configuration(params);
        params = new HashMap<>();
        params.put("topic", "openhab/**");
        Configuration condition1Config = new Configuration(params);
        params = new HashMap<>();
        params.put("itemName", "myLampItem3");
        params.put("command", "ON");
        Configuration actionConfig = new Configuration(params);
        List<Trigger> triggers = List.of(ModuleBuilder.createTrigger().withId("ItemStateChangeTrigger")
                .withTypeUID("core.GenericEventTrigger").withConfiguration(triggerConfig).build());
        Map<String, String> inputs = new HashMap<>();
        inputs.put("topic", "ItemStateChangeTrigger.topic");
        inputs.put("event", "ItemStateChangeTrigger.event");

        List<Condition> conditions = List
                .of(ModuleBuilder.createCondition().withId("EventCondition_2").withTypeUID("core.GenericEventCondition")
                        .withConfiguration(condition1Config).withInputs(inputs).build());

        List<Action> actions = List.of(ModuleBuilder.createAction().withId("ItemPostCommandAction2")
                .withTypeUID("core.ItemCommandAction").withConfiguration(actionConfig).build());

        Rule rule = RuleBuilder.create("myRule21_ConnectionTest").withTriggers(triggers).withConditions(conditions)
                .withActions(actions).withName("RuleByJAVA_API" + new Random().nextInt()).build();
        ruleRegistry.add(rule);

        logger.info("Rule created and added: {}", rule.getUID());

        List<RuleStatusInfoEvent> ruleEvents = new CopyOnWriteArrayList<>();

        EventSubscriber ruleEventHandler = new EventSubscriber() {
            @Override
            public Set<String> getSubscribedEventTypes() {
                return Set.of(RuleStatusInfoEvent.TYPE);
            }

            @Override
            public void receive(Event e) {
                logger.info("RuleEvent: {}", e.getTopic());
                ruleEvents.add((RuleStatusInfoEvent) e);
            }
        };
        registerService(ruleEventHandler);

        eventPublisher.post(ItemEventFactory.createStateEvent("myMotionItem3", OnOffType.ON));

        waitForAssert(() -> {
            assertTrue(ruleEvents.stream().filter(r -> r.getStatusInfo().getStatus() == RuleStatus.RUNNING).findFirst()
                    .isPresent());
        });
        waitForAssert(() -> {
            assertThat(ruleEngine.getStatusInfo(rule.getUID()).getStatus(), is(not(RuleStatus.RUNNING)));
        });
    }

    @Test
    public void assertThatARuleWithNonExistingModuleTypeHandlerIsAddedToTheRuleRegistryInStateUNINITIALIZED() {
        logger.info(
                "assert that a rule with non existing moduleTypeHandler is added to the ruleRegistry in state UNINITIALIZED");
        Map<String, Object> params = new HashMap<>();
        params.put("eventSource", "myMotionItem");
        params.put("eventTopic", "openhab/*");
        params.put("eventTypes", "ItemStateEvent");
        Configuration triggerConfig = new Configuration(params);
        params = new HashMap<>();
        params.put("topic", "openhab/**");
        Configuration condition1Config = new Configuration(params);
        params = new HashMap<>();
        params.put("itemName", "myLampItem3");
        params.put("command", "ON");
        Configuration actionConfig = new Configuration(params);
        List<Trigger> triggers = List.of(ModuleBuilder.createTrigger().withId("ItemStateChangeTrigger")
                .withTypeUID("GenericEventTriggerWhichDoesNotExist").withConfiguration(triggerConfig).build());
        Map<String, String> inputs = new HashMap<>();
        inputs.put("topic", "ItemStateChangeTrigger.topic");
        inputs.put("event", "ItemStateChangeTrigger.event");

        // def conditionInputs=[topicConnection] as Set
        List<Condition> conditions = List
                .of(ModuleBuilder.createCondition().withId("EventCondition_2").withTypeUID("core.GenericEventCondition")
                        .withConfiguration(condition1Config).withInputs(inputs).build());
        List<Action> actions = List.of(ModuleBuilder.createAction().withId("ItemPostCommandAction2")
                .withTypeUID("core.ItemCommandAction").withConfiguration(actionConfig).build());

        Rule rule = RuleBuilder.create("myRule21_UNINITIALIZED").withTriggers(triggers).withConditions(conditions)
                .withActions(actions).withName("RuleByJAVA_API" + new Random().nextInt()).build();
        ruleRegistry.add(rule);
        assertThat(ruleEngine.getStatusInfo(rule.getUID()).getStatus(), is(RuleStatus.UNINITIALIZED));
    }

    @Test
    public void assertThatARuleBasedOnACompositeModuleIsInitializedAndExecutedCorrectly() {
        Map<String, Object> params = new HashMap<>();
        params.put("itemName", "myMotionItem3");
        Configuration triggerConfig = new Configuration(params);

        params = new HashMap<>();
        params.put("itemName", "myLampItem3");
        params.put("command", "ON");
        Configuration actionConfig = new Configuration(params);

        List<Trigger> triggers = List.of(ModuleBuilder.createTrigger().withId("ItemStateChangeTrigger3")
                .withTypeUID("core.ItemStateChangeTrigger").withConfiguration(triggerConfig).build());
        List<Action> actions = List.of(ModuleBuilder.createAction().withId("ItemPostCommandAction3")
                .withTypeUID("core.ItemCommandAction").withConfiguration(actionConfig).build());

        Rule rule = RuleBuilder.create("myRule21" + new Random().nextInt() + "_COMPOSITE").withTriggers(triggers)
                .withActions(actions).withName("RuleByJAVA_API_WIthCompositeTrigger").build();

        logger.info("Rule created: {}", rule.getUID());

        RuleRegistry ruleRegistry = getService(RuleRegistry.class);
        ruleRegistry.add(rule);

        // TEST RULE
        waitForAssert(() -> {
            assertThat(ruleEngine.getStatusInfo(rule.getUID()).getStatus(), is(RuleStatus.IDLE));
        });

        EventPublisher eventPublisher = getService(EventPublisher.class);
        eventPublisher.post(ItemEventFactory.createStateEvent("myPresenceItem3", OnOffType.ON));

        EventSubscriber itemEventHandler = new EventSubscriber() {
            @Override
            public Set<String> getSubscribedEventTypes() {
                return Set.of(ItemCommandEvent.TYPE);
            }

            @Override
            public void receive(Event e) {
                logger.info("Event: {}", e.getTopic());
                if (e.getTopic().contains("myLampItem3")) {
                    itemEvent = e;
                }
            }
        };

        registerService(itemEventHandler);
        eventPublisher.post(ItemEventFactory.createStateEvent("myMotionItem3", OnOffType.ON));
        waitForAssert(() -> {
            assertThat(itemEvent, is(notNullValue()));
        }, 3000, 100);
        assertThat(itemEvent.getTopic(), is(equalTo("openhab/items/myLampItem3/command")));
        assertThat(((ItemCommandEvent) itemEvent).getItemCommand(), is(OnOffType.ON));
    }

    @Test
    public void assertThatRunNowMethodExecutesActionsOfTheRule() throws ItemNotFoundException {
        Configuration triggerConfig = new Configuration(Map.of("topic", "runNowEventTopic/*"));
        Map<String, Object> params = new HashMap<>();
        params.put("itemName", "myLampItem3");
        params.put("command", "TOGGLE");
        Configuration actionConfig = new Configuration(params);
        params = new HashMap<>();
        params.put("itemName", "myLampItem3");
        params.put("command", "ON");
        Configuration actionConfig2 = new Configuration(params);
        params = new HashMap<>();
        params.put("itemName", "myLampItem3");
        params.put("command", "OFFF");
        Configuration actionConfig3 = new Configuration(params);
        List<Trigger> triggers = List.of(ModuleBuilder.createTrigger().withId("GenericEventTriggerId")
                .withTypeUID("core.GenericEventTrigger").withConfiguration(triggerConfig).build());
        List<Action> actions = List.of(
                ModuleBuilder.createAction().withId("ItemPostCommandActionId").withTypeUID("core.ItemCommandAction")
                        .withConfiguration(actionConfig).build(),
                ModuleBuilder.createAction().withId("ItemPostCommandActionId2").withTypeUID("core.ItemCommandAction")
                        .withConfiguration(actionConfig2).build(),
                ModuleBuilder.createAction().withId("ItemPostCommandActionId3").withTypeUID("core.ItemCommandAction")
                        .withConfiguration(actionConfig3).build());

        Rule rule = RuleBuilder.create("runNowRule" + new Random().nextInt()).withTriggers(triggers)
                .withActions(actions).build();
        logger.info("Rule created: {}", rule.getUID());

        ruleRegistry.add(rule);

        // TEST RULE
        waitForAssert(() -> {
            assertThat(ruleEngine.getStatusInfo(rule.getUID()).getStatus(), is(RuleStatus.IDLE));
        }, 3000, 100);

        EventSubscriber itemEventHandler = new EventSubscriber() {
            @Override
            public Set<String> getSubscribedEventTypes() {
                return Set.of(ItemCommandEvent.TYPE);
            }

            @Override
            public void receive(Event e) {
                logger.info("Event: {}", e.getTopic());
                if (e.getTopic().contains("myLampItem3")) {
                    itemEvent = e;
                }
            }
        };
        registerService(itemEventHandler);

        ruleEngine.runNow(rule.getUID());
        waitForAssert(() -> {
            assertThat(itemEvent, is(notNullValue()));
        }, 3000, 100);
        waitForAssert(() -> {
            assertThat(((ItemCommandEvent) itemEvent).getItemCommand(), is(OnOffType.ON));
        }, 3000, 100);

        ruleRegistry.remove(rule.getUID());
    }

    @Test
    public void assertThatRunAsyncMethodExecutesActionsOfTheRule() throws ItemNotFoundException {
        Configuration triggerConfig = new Configuration(Map.of("topic", "runNowEventTopic/*"));
        Map<String, Object> params = new HashMap<>();
        params.put("itemName", "myLampItem3");
        params.put("command", "TOGGLE");
        Configuration actionConfig = new Configuration(params);
        params = new HashMap<>();
        params.put("itemName", "myLampItem3");
        params.put("command", "ON");
        Configuration actionConfig2 = new Configuration(params);
        params = new HashMap<>();
        params.put("itemName", "myLampItem3");
        params.put("command", "OFFF");
        Configuration actionConfig3 = new Configuration(params);
        List<Trigger> triggers = List.of(ModuleBuilder.createTrigger().withId("GenericEventTriggerId")
                .withTypeUID("core.GenericEventTrigger").withConfiguration(triggerConfig).build());
        List<Action> actions = List.of(
                ModuleBuilder.createAction().withId("ItemPostCommandActionId").withTypeUID("core.ItemCommandAction")
                        .withConfiguration(actionConfig).build(),
                ModuleBuilder.createAction().withId("ItemPostCommandActionId2").withTypeUID("core.ItemCommandAction")
                        .withConfiguration(actionConfig2).build(),
                ModuleBuilder.createAction().withId("ItemPostCommandActionId3").withTypeUID("core.ItemCommandAction")
                        .withConfiguration(actionConfig3).build());

        Rule rule = RuleBuilder.create("runNowRule" + new Random().nextInt()).withTriggers(triggers)
                .withActions(actions).build();
        logger.info("Rule created: {}", rule.getUID());

        ruleRegistry.add(rule);

        // TEST RULE
        waitForAssert(() -> {
            assertThat(ruleEngine.getStatusInfo(rule.getUID()).getStatus(), is(RuleStatus.IDLE));
        }, 3000, 100);

        EventSubscriber itemEventHandler = new EventSubscriber() {
            @Override
            public Set<String> getSubscribedEventTypes() {
                return Set.of(ItemCommandEvent.TYPE);
            }

            @Override
            public void receive(Event e) {
                logger.info("Event: {}", e.getTopic());
                if (e.getTopic().contains("myLampItem3")) {
                    itemEvent = e;
                }
            }
        };
        registerService(itemEventHandler);

        ruleEngine.runAsync(rule.getUID());
        waitForAssert(() -> {
            assertThat(itemEvent, is(notNullValue()));
        }, 3000, 100);
        waitForAssert(() -> {
            assertThat(((ItemCommandEvent) itemEvent).getItemCommand(), is(OnOffType.ON));
        }, 3000, 100);

        ruleRegistry.remove(rule.getUID());
    }

    @Test
    public void assertThatRunAsyncWithResultReportsACompletedRun() throws Exception {
        Rule rule = addResultRule(List.of(), List.of(resultAction("first", "ok")));

        RuleRunResult result = ruleEngine.runAsyncWithResult(rule.getUID(), true, Map.of("input", "value")).get(5,
                TimeUnit.SECONDS);

        assertThat(result.outcome(), is(Outcome.COMPLETED));
        assertThat(result.error(), is(nullValue()));
        assertThat(result.context().get("input"), is("value"));
        assertThat(result.context().get("first.ran"), is(true));
        ruleRegistry.remove(rule.getUID());
    }

    @Test
    public void assertThatRunAsyncWithResultReportsUnmetConditions() throws Exception {
        Condition lampIsOn = ModuleBuilder.createCondition().withId("lampIsOn").withTypeUID("core.ItemStateCondition")
                .withConfiguration(new Configuration(Map.of("itemName", "myLampItem", "operator", "=", "state", "ON")))
                .build();
        Rule rule = addResultRule(List.of(lampIsOn), List.of(resultAction("first", "ok")));

        RuleRunResult result = ruleEngine.runAsyncWithResult(rule.getUID(), true, null).get(5, TimeUnit.SECONDS);

        assertThat(result.outcome(), is(Outcome.CONDITIONS_NOT_MET));
        assertThat(result.context().get("first.ran"), is(nullValue()));
        ruleRegistry.remove(rule.getUID());
    }

    @Test
    public void assertThatRunAsyncWithResultReportsAFailedAction() throws Exception {
        Rule rule = addResultRule(List.of(), List.of(resultAction("first", "error"), resultAction("second", "ok")));

        RuleRunResult result = ruleEngine.runAsyncWithResult(rule.getUID(), true, null).get(5, TimeUnit.SECONDS);

        assertThat(result.outcome(), is(Outcome.FAILED));
        assertThat(result.error(), is(instanceOf(IllegalStateException.class)));
        assertThat(result.context().get("second.ran"), is(true));
        ruleRegistry.remove(rule.getUID());
    }

    @Test
    public void assertThatRunAsyncWithResultReportsAHandledActionFailure() throws Exception {
        Rule rule = addResultRule(List.of(), List.of(resultAction("first", "handled"), resultAction("second", "ok")));

        RuleRunResult result = ruleEngine.runAsyncWithResult(rule.getUID(), true, null).get(5, TimeUnit.SECONDS);

        assertThat(result.outcome(), is(Outcome.FAILED));
        assertThat(result.error(), is(instanceOf(ActionFailedException.class)));
        assertThat(result.context().get("second.ran"), is(true));
        ruleRegistry.remove(rule.getUID());
    }

    @Test
    public void assertThatATriggeredRunGoesOnAfterAHandledActionFailure() throws Exception {
        Trigger trigger = ModuleBuilder.createTrigger().withId("trigger").withTypeUID("core.GenericEventTrigger")
                .withConfiguration(
                        new Configuration(Map.of("topic", "openhab/items/resultRuleItem/*", "types", "ItemStateEvent")))
                .build();
        Rule rule = addResultRule(List.of(trigger), List.of(),
                List.of(resultAction("first", "handled"), resultAction("second", "ok")));

        Objects.requireNonNull(eventPublisher).post(ItemEventFactory.createStateEvent("resultRuleItem", OnOffType.ON));

        waitForAssert(() -> {
            assertThat(ranActions, contains("first", "second"));
        });
        ruleRegistry.remove(rule.getUID());
    }

    @Test
    public void assertThatRunAsyncWithResultReportsARuleThatDoesNotRun() throws Exception {
        assertThat(ruleEngine.runAsyncWithResult("noSuchRule", true, null).get(5, TimeUnit.SECONDS).outcome(),
                is(Outcome.NOT_RUN));
        assertThrows(ExecutionException.class,
                () -> ruleEngine.runAsync("noSuchRule", true, null).get(5, TimeUnit.SECONDS));

        Rule rule = addResultRule(List.of(), List.of(resultAction("first", "ok")));
        ruleEngine.setEnabled(rule.getUID(), false);

        RuleRunResult result = ruleEngine.runAsyncWithResult(rule.getUID(), true, null).get(5, TimeUnit.SECONDS);

        assertThat(result.outcome(), is(Outcome.NOT_RUN));
        assertThat(ranActions, hasSize(0));
        ruleRegistry.remove(rule.getUID());
    }

    @Test
    public void assertThatRunAsyncWithResultDoesNotRunBeforeTheRuleEngineStarts() throws Exception {
        Rule rule = addResultRule(List.of(), List.of(resultAction("first", "ok")));
        RuleEngineImpl engine = (RuleEngineImpl) ruleEngine;

        engine.onReadyMarkerRemoved(new ReadyMarker("", ""));
        try {
            assertThat(ruleEngine.runAsyncWithResult(rule.getUID(), false, null).get(5, TimeUnit.SECONDS).outcome(),
                    is(Outcome.NOT_RUN));
            assertThat(ranActions, hasSize(0));
        } finally {
            engine.onReadyMarkerAdded(new ReadyMarker("", ""));
            waitForAssert(() -> assertThat(engine.isStarted(), is(true)), 5000, 100);
        }

        assertThat(ruleEngine.runAsyncWithResult(rule.getUID(), false, null).get(5, TimeUnit.SECONDS).outcome(),
                is(Outcome.COMPLETED));
        ruleRegistry.remove(rule.getUID());
    }

    @Test
    public void assertThatARunCancelledBeforeItStartsIsSkipped() throws Exception {
        release = new CountDownLatch(1);
        Rule rule = addResultRule(List.of(), List.of(resultAction("first", "block")));
        Future<RuleRunResult> running = ruleEngine.runAsyncWithResult(rule.getUID(), false, null);
        waitForAssert(() -> {
            assertThat(ranActions, hasSize(1));
        });
        Future<RuleRunResult> queued = ruleEngine.runAsyncWithResult(rule.getUID(), false, null);

        queued.cancel(false);
        release.countDown();

        assertThat(running.get(5, TimeUnit.SECONDS).outcome(), is(Outcome.COMPLETED));
        assertThat(ruleEngine.runAsyncWithResult(rule.getUID(), false, null).get(5, TimeUnit.SECONDS).outcome(),
                is(Outcome.COMPLETED));
        assertThat(ranActions, hasSize(2));
        ruleRegistry.remove(rule.getUID());
    }

    @Test
    public void assertThatCancellingARunningRunKeepsTheNextOneWaiting() throws Exception {
        release = new CountDownLatch(1);
        Rule rule = addResultRule(List.of(), List.of(resultAction("first", "block")));
        Future<RuleRunResult> running = ruleEngine.runAsyncWithResult(rule.getUID(), false, null);
        waitForAssert(() -> {
            assertThat(ranActions, hasSize(1));
        });

        running.cancel(false);
        Future<RuleRunResult> next = ruleEngine.runAsyncWithResult(rule.getUID(), false, null);
        release.countDown();

        assertThat(next.get(5, TimeUnit.SECONDS).outcome(), is(Outcome.COMPLETED));
        assertThat(ranActions, hasSize(2));
        ruleRegistry.remove(rule.getUID());
    }

    @Test
    public void assertThatDisablingARuleEndsItsQueuedRuns() throws Exception {
        release = new CountDownLatch(1);
        Rule rule = addResultRule(List.of(), List.of(resultAction("first", "block")));
        Future<RuleRunResult> running = ruleEngine.runAsyncWithResult(rule.getUID(), false, null);
        waitForAssert(() -> {
            assertThat(ranActions, hasSize(1));
        });
        Future<RuleRunResult> queued = ruleEngine.runAsyncWithResult(rule.getUID(), false, null);
        Future<Map<String, @Nullable Object>> queuedAsync = ruleEngine.runAsync(rule.getUID(), false, null);

        ruleEngine.setEnabled(rule.getUID(), false);
        release.countDown();

        assertThat(queued.get(5, TimeUnit.SECONDS).outcome(), is(Outcome.NOT_RUN));
        assertThrows(CancellationException.class, () -> queuedAsync.get(5, TimeUnit.SECONDS));
        assertThat(running.get(5, TimeUnit.SECONDS).outcome(), is(Outcome.COMPLETED));
        assertThat(ranActions, hasSize(1));
        ruleRegistry.remove(rule.getUID());
    }

    @Test
    public void assertThatRunAsyncWithResultReportsARunStoppedPartway() throws Exception {
        release = new CountDownLatch(1);
        Rule rule = addResultRule(List.of(), List.of(resultAction("first", "block"), resultAction("second", "ok")));
        Future<RuleRunResult> running = ruleEngine.runAsyncWithResult(rule.getUID(), false, null);
        waitForAssert(() -> {
            assertThat(ranActions, hasSize(1));
        });

        ruleEngine.setEnabled(rule.getUID(), false);
        release.countDown();

        RuleRunResult result = running.get(5, TimeUnit.SECONDS);
        assertThat(result.outcome(), is(Outcome.STOPPED));
        assertThat(result.error(), is(nullValue()));
        assertThat(ranActions, contains("first"));
        ruleRegistry.remove(rule.getUID());
    }

    @Test
    public void assertThatTheToolOfARuleFollowsTheRule() {
        ToolRegistry toolRegistry = Objects.requireNonNull(getService(ToolRegistry.class));
        ToolExecutor toolExecutor = Objects.requireNonNull(getService(ToolExecutor.class));
        Rule rule = addResultRule(List.of(toolTrigger(false)), List.of(), List.of(resultAction("first", "reply")));
        String toolUID = "rule:" + rule.getUID();

        waitForAssert(() -> assertThat(toolRegistry.get(toolUID), is(notNullValue())), 3000, 100);
        Tool tool = Objects.requireNonNull(toolRegistry.get(toolUID));
        assertThat(tool.getDescription(null), is("Plays a station"));
        assertThat(tool.getSentences(null), contains("play {station}"));
        assertThat(tool.isAdminOnly(), is(false));
        assertThat(toolExecutor.call(toolUID, Map.of("station", "Jazz"), TOOL_CONTEXT, false),
                is(new ToolExecutor.Outcome(ToolExecutor.Outcome.Status.DONE, "Playing Jazz")));

        ruleEngine.setEnabled(rule.getUID(), false);
        waitForAssert(() -> assertThat(toolRegistry.get(toolUID), is(nullValue())), 3000, 100);

        ruleEngine.setEnabled(rule.getUID(), true);
        waitForAssert(() -> assertThat(toolRegistry.get(toolUID), is(notNullValue())), 3000, 100);

        ruleRegistry
                .update(RuleBuilder.create(rule).withName("Radio").withTriggers(List.of(toolTrigger(true))).build());
        waitForAssert(() -> {
            Tool updated = toolRegistry.get(toolUID);
            assertThat(updated, is(notNullValue()));
            assertThat(Objects.requireNonNull(updated).getLabel(null), is("Radio"));
            assertThat(Objects.requireNonNull(updated).isAdminOnly(), is(true));
        }, 3000, 100);

        ruleRegistry.remove(rule.getUID());
        waitForAssert(() -> assertThat(toolRegistry.get(toolUID), is(nullValue())), 3000, 100);
    }

    @Test
    public void assertThatARuleToolDeclinesWhenConditionsAreNotMet() {
        ToolRegistry toolRegistry = Objects.requireNonNull(getService(ToolRegistry.class));
        ToolExecutor toolExecutor = Objects.requireNonNull(getService(ToolExecutor.class));
        Condition lampIsOn = ModuleBuilder.createCondition().withId("lampIsOn").withTypeUID("core.ItemStateCondition")
                .withConfiguration(new Configuration(Map.of("itemName", "myLampItem", "operator", "=", "state", "ON")))
                .build();
        Rule rule = addResultRule(List.of(toolTrigger(false)), List.of(lampIsOn),
                List.of(resultAction("first", "reply")));
        String toolUID = "rule:" + rule.getUID();
        waitForAssert(() -> assertThat(toolRegistry.get(toolUID), is(notNullValue())), 3000, 100);

        ToolExecutor.Outcome outcome = toolExecutor.call(toolUID, Map.of("station", "Jazz"), TOOL_CONTEXT, false);

        assertThat(outcome.status(), is(ToolExecutor.Outcome.Status.DECLINED));
        ruleRegistry.remove(rule.getUID());
    }

    private Trigger toolTrigger(boolean adminOnly) {
        return ModuleBuilder.createTrigger().withId("tool").withTypeUID("core.ToolCallTrigger")
                .withConfiguration(new Configuration(
                        Map.of("description", "Plays a station", "inputs", List.of("station | string | true"),
                                "sentences", List.of("play {station}"), "adminOnly", adminOnly)))
                .build();
    }

    /**
     * @param mode {@code ok}, {@code error} to throw an error, {@code handled} to throw an
     *            {@link ActionFailedException}, {@code block} to wait for {@link #release}, or {@code reply} to reply
     *            to the call of the tool trigger {@code tool}
     */
    private Action resultAction(String id, String mode) {
        return ModuleBuilder.createAction().withId(id).withTypeUID(RESULT_ACTION_TYPE)
                .withConfiguration(new Configuration(Map.of("mode", mode))).build();
    }

    private Rule addResultRule(List<Condition> conditions, List<Action> actions) {
        return addResultRule(List.of(), conditions, actions);
    }

    /**
     * Adds a rule whose actions are of a test type. Such an action adds its ID to {@link #ranActions}. It outputs
     * {@code ran} unless its mode makes it fail.
     */
    private Rule addResultRule(List<Trigger> triggers, List<Condition> conditions, List<Action> actions) {
        ActionType actionType = new ActionType(RESULT_ACTION_TYPE,
                List.of(ConfigDescriptionParameterBuilder.create("mode", ConfigDescriptionParameter.Type.TEXT).build()),
                null);
        registerService(new ModuleTypeProvider() {
            @Override
            public void addProviderChangeListener(ProviderChangeListener<ModuleType> listener) {
            }

            @Override
            public Collection<ModuleType> getAll() {
                return Set.of(actionType);
            }

            @Override
            public void removeProviderChangeListener(ProviderChangeListener<ModuleType> listener) {
            }

            @Override
            @SuppressWarnings("unchecked")
            public <T extends ModuleType> @Nullable T getModuleType(String uid, @Nullable Locale locale) {
                return RESULT_ACTION_TYPE.equals(uid) ? (T) actionType : null;
            }

            @Override
            @SuppressWarnings("unchecked")
            public <T extends ModuleType> Collection<T> getModuleTypes(@Nullable Locale locale) {
                return (Collection<T>) Set.of(actionType);
            }
        });
        registerService(new ModuleHandlerFactory() {
            @Override
            public Collection<String> getTypes() {
                return Set.of(RESULT_ACTION_TYPE);
            }

            @Override
            public @Nullable ModuleHandler getHandler(Module module, String ruleUID) {
                return new BaseActionModuleHandler((Action) module) {
                    @Override
                    public @Nullable Map<String, @Nullable Object> execute(Map<String, Object> context) {
                        ranActions.add(module.getId());
                        switch (String.valueOf(module.getConfiguration().get("mode"))) {
                            case "error" -> throw new IllegalStateException("Action failed on purpose");
                            case "handled" -> throw new ActionFailedException("Action failed on purpose");
                            case "block" -> {
                                try {
                                    release.await(5, TimeUnit.SECONDS);
                                } catch (InterruptedException e) {
                                    Thread.currentThread().interrupt();
                                }
                            }
                            case "reply" -> ((RuleToolCall) Objects.requireNonNull(context.get("tool.toolCall")))
                                    .reply("Playing " + context.get("tool.station"));
                            default -> {
                            }
                        }
                        return Map.of("ran", true);
                    }
                };
            }

            @Override
            public void ungetHandler(Module module, String ruleUID, ModuleHandler handler) {
            }
        });

        Rule rule = RuleBuilder.create("resultRule" + new Random().nextInt()).withTriggers(triggers)
                .withConditions(conditions).withActions(actions).build();
        ruleRegistry.add(rule);
        waitForAssert(() -> {
            assertThat(ruleEngine.getStatus(rule.getUID()), is(RuleStatus.IDLE));
        }, 3000, 100);
        return rule;
    }

    @Test
    public void assertThatRuleCanBeUpdated() throws ItemNotFoundException {
        Configuration triggerConfig = new Configuration(Map.of("topic", "runNowEventTopic/*"));
        Map<String, Object> params = new HashMap<>();
        params.put("itemName", "myLampItem3");
        params.put("command", "ON");
        Configuration actionConfig = new Configuration(params);
        List<Trigger> triggers = List.of(ModuleBuilder.createTrigger().withId("GenericEventTriggerId")
                .withTypeUID("core.GenericEventTrigger").withConfiguration(triggerConfig).build());
        List<Action> actions = List.of(ModuleBuilder.createAction().withId("ItemPostCommandActionId")
                .withTypeUID("core.ItemCommandAction").withConfiguration(actionConfig).build());

        String ruleId = "runNowRule" + new Random().nextInt();
        Rule rule = RuleBuilder.create(ruleId).withTriggers(triggers).withActions(actions).build();
        logger.info("Rule created: {}", rule.getUID());

        ruleRegistry.add(rule);

        // TEST RULE
        waitForAssert(() -> {
            assertThat(ruleEngine.getStatusInfo(rule.getUID()).getStatus(), is(RuleStatus.IDLE));
        }, 3000, 100);

        EventSubscriber itemEventHandler = new EventSubscriber() {
            @Override
            public Set<String> getSubscribedEventTypes() {
                return Set.of(ItemCommandEvent.TYPE);
            }

            @Override
            public void receive(Event e) {
                logger.info("Event: {}", e.getTopic());
                if (e.getTopic().contains("myLampItem3")) {
                    itemEvent = e;
                }
            }
        };
        registerService(itemEventHandler);

        ruleEngine.runNow(rule.getUID());
        waitForAssert(() -> {
            assertThat(itemEvent, is(notNullValue()));
        }, 3000, 100);
        waitForAssert(() -> {
            assertThat(((ItemCommandEvent) itemEvent).getItemCommand(), is(OnOffType.ON));
        }, 3000, 100);

        params.put("command", "OFF");
        actionConfig = new Configuration(params);
        actions = List.of(ModuleBuilder.createAction().withId("ItemPostCommandActionId")
                .withTypeUID("core.ItemCommandAction").withConfiguration(actionConfig).build());

        Rule updatedRule = RuleBuilder.create(ruleId).withTriggers(triggers).withActions(actions).build();
        ruleRegistry.update(updatedRule);
        waitForAssert(() -> {
            assertThat(ruleEngine.getStatusInfo(updatedRule.getUID()).getStatus(), is(RuleStatus.IDLE));
        }, 3000, 100);
        logger.info("Rule updated: {}", updatedRule.getUID());
        itemEvent = null;

        ruleEngine.runNow(updatedRule.getUID());
        waitForAssert(() -> {
            assertThat(itemEvent, is(notNullValue()));
        }, 3000, 100);
        waitForAssert(() -> {
            assertThat(((ItemCommandEvent) itemEvent).getItemCommand(), is(OnOffType.OFF));
        }, 3000, 100);

        ruleRegistry.remove(updatedRule.getUID());
    }

    @Test
    public void testChainOfCompositeModules() throws ItemNotFoundException {
        Configuration triggerConfig = new Configuration(Map.of("itemName", "myMotionItem4"));
        Map<String, Object> params = new HashMap<>();
        params.put("itemName", "myLampItem4");
        params.put("command", "ON");
        Configuration actionConfig = new Configuration(params);
        List<Trigger> triggers = List.of(ModuleBuilder.createTrigger().withId("ItemStateChangeTrigger4")
                .withTypeUID("core.ItemStateChangeTrigger").withConfiguration(triggerConfig).build());
        List<Action> actions = List.of(ModuleBuilder.createAction().withId("ItemPostCommandAction4")
                .withTypeUID("core.ItemCommandAction").withConfiguration(actionConfig).build());

        Rule rule = RuleBuilder.create("myRule21" + new Random().nextInt() + "_COMPOSITE").withTriggers(triggers)
                .withActions(actions).withName("RuleByJAVA_API_ChainedComposite").build();
        logger.info("Rule created: {}", rule.getUID());

        RuleRegistry ruleRegistry = getService(RuleRegistry.class);
        ruleRegistry.add(rule);

        // TEST RULE
        waitForAssert(() -> {
            assertThat(ruleEngine.getStatusInfo(rule.getUID()).getStatus(), is(RuleStatus.IDLE));
        });

        EventPublisher eventPublisher = getService(EventPublisher.class);
        // prepare the presenceItems state to be on to match the second condition of the rule
        eventPublisher.post(ItemEventFactory.createStateEvent("myPresenceItem4", OnOffType.ON));

        EventSubscriber itemEventHandler = new EventSubscriber() {
            @Override
            public Set<String> getSubscribedEventTypes() {
                return Set.of(ItemCommandEvent.TYPE);
            }

            @Override
            public void receive(Event e) {
                logger.info("Event: {}", e.getTopic());
                if (e.getTopic().contains("myLampItem4")) {
                    itemEvent = e;
                }
            }
        };

        registerService(itemEventHandler);
        // causing the event to trigger the rule
        eventPublisher.post(ItemEventFactory.createStateEvent("myMotionItem4", OnOffType.ON));
        waitForAssert(() -> {
            assertThat(itemEvent, is(notNullValue()));
        }, 5000, 100);
        assertThat(itemEvent.getTopic(), is(equalTo("openhab/items/myLampItem4/command")));
        assertThat(((ItemCommandEvent) itemEvent).getItemCommand(), is(OnOffType.ON));
    }

    @Test
    public void assertARuleAddedByApiIsExecutedAsExpected() {
        logger.info("assert a rule added by api is executed as expected");
        // Creation of RULE
        Map<String, Object> params = new HashMap<>();
        params.put("topic", "openhab/items/myMotionItem2/*");
        params.put("types", "ItemStateEvent");
        Configuration triggerConfig = new Configuration(params);
        params = new HashMap<>();
        params.put("itemName", "myLampItem2");
        params.put("command", "ON");
        Configuration actionConfig = new Configuration(params);
        List<Trigger> triggers = List.of(ModuleBuilder.createTrigger().withId("ItemStateChangeTrigger2")
                .withTypeUID("core.GenericEventTrigger").withConfiguration(triggerConfig).build());
        List<Action> actions = List.of(ModuleBuilder.createAction().withId("ItemPostCommandAction2")
                .withTypeUID("core.ItemCommandAction").withConfiguration(actionConfig).build());

        Rule rule = RuleBuilder.create("myRule21").withTriggers(triggers).withActions(actions)
                .withName("RuleByJAVA_API").withTags("myRule21").build();
        logger.info("Rule created: {}", rule.getUID());

        ruleRegistry.add(rule);
        ruleEngine.setEnabled(rule.getUID(), true);
        ruleRegistry.remove(rule.getUID());
    }

    @Test
    public void assertThatARuleCanBeAddedByARuleProvider() {
        logger.info("assert that a rule can be added by a ruleProvider");
        Rule rule = createSimpleRule();

        RuleProvider ruleProvider = new RuleProvider() {
            @Override
            public void addProviderChangeListener(ProviderChangeListener<Rule> listener) {
            }

            @Override
            public Collection<Rule> getAll() {
                return Set.of(rule);
            }

            @Override
            public void removeProviderChangeListener(ProviderChangeListener<Rule> listener) {
            }
        };

        registerService(ruleProvider);
        assertThat(ruleRegistry.get(rule.getUID()), is(notNullValue()));
        unregisterService(ruleProvider);
        assertThat(ruleRegistry.get(rule.getUID()), is(nullValue()));

        Rule rule2 = createSimpleRule();
        assertThat(ruleRegistry.get(rule2.getUID()), is(nullValue()));
        managedRuleProvider.add(rule2);
        assertThat(ruleRegistry.get(rule2.getUID()), is(notNullValue()));
        managedRuleProvider.remove(rule2.getUID());
        assertThat(ruleRegistry.get(rule2.getUID()), is(nullValue()));
    }

    @Test
    public void assertThatARuleCreatedFromATemplateIsExecutedAsExpected() {
        logger.info("assert that a rule created from a template is executed as expected");
        TemplateRegistry<?> templateRegistry = getService(TemplateRegistry.class);
        assertThat(templateRegistry, is(notNullValue()));
        waitForAssert(() -> {
            Template template;
            template = templateRegistry.get("SimpleTestTemplate");
            assertThat(template, is(notNullValue()));
            assertThat(template.getTags(), is(notNullValue()));
            assertThat(template.getTags().size(), is(not(0)));
        });

        Map<String, Object> configs = new HashMap<>();
        configs.put("onItem", "templ_MotionItem");
        configs.put("ifState", "ON");
        configs.put("updateItem", "templ_LampItem");
        configs.put("updateCommand", "ON");
        Rule templateRule = RuleBuilder.create("templateRuleUID").withTemplateUID("SimpleTestTemplate")
                .withTemplateState(TemplateState.PENDING).withConfiguration(new Configuration(configs)).build();
        ruleRegistry.add(templateRule);
        assertThat(ruleRegistry.get(templateRule.getUID()), is(notNullValue()));

        EventSubscriber itemEventHandler = new EventSubscriber() {
            @Override
            public Set<String> getSubscribedEventTypes() {
                return Set.of(ItemCommandEvent.TYPE);
            }

            @Override
            public void receive(Event e) {
                logger.info("Event: {}", e.getTopic());
                if (e.getTopic().contains("templ_LampItem")) {
                    itemEvent = e;
                }
            }
        };
        registerService(itemEventHandler);

        // causing the event to trigger the rule
        eventPublisher.post(ItemEventFactory.createStateEvent("templ_MotionItem", OnOffType.ON));
        waitForAssert(() -> {
            assertThat(itemEvent, is(notNullValue()));
        });
        assertThat(itemEvent.getTopic(), is(equalTo("openhab/items/templ_LampItem/command")));
        assertThat(((ItemCommandEvent) itemEvent).getItemCommand(), is(OnOffType.ON));
    }

    @Test
    public void assertThatARuleCreatedFromAMoreComplexTemplateIsExecutedAsExpected() {
        logger.info("assert that a rule created from a more complex template is executed as expected");
        TemplateRegistry<?> templateRegistry = getService(TemplateRegistry.class);
        assertThat(templateRegistry, is(notNullValue()));
        waitForAssert(() -> {
            Template template;
            template = templateRegistry.get("TestTemplateWithCompositeModules");
            assertThat(template, is(notNullValue()));
            assertThat(template.getTags(), is(notNullValue()));
            assertThat(template.getTags().size(), is(not(0)));
        });

        Map<String, Object> configs = new HashMap<>();
        configs.put("onItem", "xtempl_MotionItem");
        configs.put("ifState", ".*ON.*");
        configs.put("updateItem", "xtempl_LampItem");
        configs.put("updateCommand", "ON");
        Configuration config = new Configuration(configs);
        Rule templateRule = RuleBuilder.create("xtemplateRuleUID").withTemplateUID("TestTemplateWithCompositeModules")
                .withTemplateState(TemplateState.PENDING).withConfiguration(config).build();

        ruleRegistry.add(templateRule);
        assertThat(ruleRegistry.get(templateRule.getUID()), is(notNullValue()));
        waitForAssert(() -> {
            assertThat(ruleRegistry.get(templateRule.getUID()), is(notNullValue()));
            assertThat(ruleEngine.getStatus(templateRule.getUID()), is(RuleStatus.IDLE));
        });

        EventSubscriber itemEventHandler = new EventSubscriber() {
            @Override
            public Set<String> getSubscribedEventTypes() {
                return Set.of(ItemCommandEvent.TYPE);
            }

            @Override
            public void receive(Event e) {
                logger.info("Event: {}", e.getTopic());
                if (e.getTopic().contains("xtempl_LampItem")) {
                    itemEvent = e;
                }
            }
        };
        registerService(itemEventHandler);

        // bring the rule to execution:
        eventPublisher.post(ItemEventFactory.createStateEvent("xtempl_MotionItem", OnOffType.ON));

        waitForAssert(() -> {
            assertThat(itemEvent, is(notNullValue()));
        });
        assertThat(itemEvent.getTopic(), is(equalTo("openhab/items/xtempl_LampItem/command")));
        assertThat(((ItemCommandEvent) itemEvent).getItemCommand(), is(OnOffType.ON));
    }

    @Test
    public void testModuleTypeProviderAndTemplateProvider() {
        logger.info("test ModuleTypeProvider and TemplateProvider");
        TemplateRegistry<RuleTemplate> templateRegistry = getService(TemplateRegistry.class);
        ModuleTypeRegistry moduleTypeRegistry = getService(ModuleTypeRegistry.class);
        String templateUID = "testTemplate1";
        Set<String> tags = Set.of("test", "testTag");
        List<Trigger> templateTriggers = List.of();
        List<Condition> templateConditions = List.of();
        List<Action> templateActions = List.of();
        List<ConfigDescriptionParameter> templateConfigDescriptionParameters = List
                .of(ConfigDescriptionParameterBuilder.create("param", ConfigDescriptionParameter.Type.TEXT).build());
        RuleTemplate template = new RuleTemplate(templateUID, "Test template Label", "Test template description", tags,
                templateTriggers, templateConditions, templateActions, templateConfigDescriptionParameters,
                Visibility.VISIBLE);

        String triggerTypeUID = "testTrigger1";
        TriggerType triggerType = new TriggerType(triggerTypeUID, templateConfigDescriptionParameters, null);
        String actionTypeUID = "testAction1";
        ActionType actionType = new ActionType(actionTypeUID, templateConfigDescriptionParameters, null);

        RuleTemplateProvider templateProvider = new RuleTemplateProvider() {
            @Override
            public @Nullable RuleTemplate getTemplate(String uid, @Nullable Locale locale) {
                if (uid.equals(templateUID)) {
                    return template;
                } else {
                    return null;
                }
            }

            @Override
            public Collection<RuleTemplate> getTemplates(@Nullable Locale locale) {
                return Set.of(template);
            }

            @Override
            public void addProviderChangeListener(ProviderChangeListener<RuleTemplate> listener) {
            }

            @Override
            public Collection<RuleTemplate> getAll() {
                return Set.of(template);
            }

            @Override
            public void removeProviderChangeListener(ProviderChangeListener<RuleTemplate> listener) {
            }
        };

        ModuleTypeProvider moduleTypeProvider = new ModuleTypeProvider() {
            @Override
            public void addProviderChangeListener(ProviderChangeListener<ModuleType> listener) {
            }

            @Override
            public Collection<ModuleType> getAll() {
                return Set.of(triggerType, actionType);
            }

            @Override
            public void removeProviderChangeListener(ProviderChangeListener<ModuleType> listener) {
            }

            @Override
            public <T extends ModuleType> @Nullable T getModuleType(String uid, @Nullable Locale locale) {
                if (uid.equals(triggerTypeUID)) {
                    return (T) triggerType;
                } else if (uid.equals(actionTypeUID)) {
                    return (T) actionType;
                } else {
                    return null;
                }
            }

            @Override
            public <T extends ModuleType> Collection<T> getModuleTypes(@Nullable Locale locale) {
                return (Collection<T>) Set.of(triggerType, actionType);
            }
        };

        registerService(templateProvider);
        assertThat(templateRegistry.get(templateUID), is(notNullValue()));
        unregisterService(templateProvider);
        assertThat(templateRegistry.get(templateUID), is(nullValue()));

        registerService(moduleTypeProvider);
        assertThat(moduleTypeRegistry.get(actionTypeUID), is(notNullValue()));
        assertThat(moduleTypeRegistry.get(triggerTypeUID), is(notNullValue()));
        unregisterService(moduleTypeProvider);
        assertThat(moduleTypeRegistry.get(actionTypeUID), is(nullValue()));
        assertThat(moduleTypeRegistry.get(triggerTypeUID), is(nullValue()));
    }

    /**
     * creates a simple rule
     */
    private Rule createSimpleRule() {
        logger.info("createSimpleRule");
        int rand = new Random().nextInt();

        Map<String, Object> configs = new HashMap<>();
        configs.put("topic", "openhab/items/myMotionItem2/*");
        configs.put("types", "ItemStateEvent");
        Configuration triggerConfig = new Configuration(configs);
        configs = new HashMap<>();
        configs.put("itemName", "myLampItem2");
        configs.put("command", "ON");
        Configuration actionConfig = new Configuration(configs);
        String triggerUID = "ItemStateChangeTrigger_" + rand;
        List<Trigger> triggers = List.of(ModuleBuilder.createTrigger().withId(triggerUID)
                .withTypeUID("core.GenericEventTrigger").withConfiguration(triggerConfig).build());
        List<Action> actions = List.of(ModuleBuilder.createAction().withId("ItemPostCommandAction_" + rand)
                .withTypeUID("core.ItemCommandAction").withConfiguration(actionConfig).build());

        Rule rule = RuleBuilder.create("myRule_" + rand).withTriggers(triggers).withActions(actions)
                .withName("RuleByJAVA_API_" + rand).build();
        logger.info("Rule created: {}", rule.getUID());
        return rule;
    }

    @Test
    public void assertARuleWithGenericConditionWorks() throws ItemNotFoundException {
        int random = new Random().nextInt(100000);
        logger.info("assert a rule with generic condition works");
        // Creation of RULE
        Map<String, Object> configs = new HashMap<>();
        configs.put("topic", "openhab/items/myMotionItem5/*");
        configs.put("types", "ItemStateEvent");
        Configuration triggerConfig = new Configuration(configs);
        configs = new HashMap<>();
        configs.put("operator", "matches");
        configs.put("right", ".*ON.*");
        configs.put("inputproperty", "payload");
        Configuration condition1Config = new Configuration(configs);
        configs = new HashMap<>();
        configs.put("operator", "=");
        configs.put("right", "myMotionItem5");
        configs.put("inputproperty", "itemName");
        Configuration condition2Config = new Configuration(configs);
        configs = new HashMap<>();
        configs.put("itemName", "myLampItem5");
        configs.put("command", "ON");
        Configuration actionConfig = new Configuration(configs);
        String triggerId = "ItemStateChangeTrigger" + random;
        List<Trigger> triggers = List.of(ModuleBuilder.createTrigger().withId(triggerId)
                .withTypeUID("core.GenericEventTrigger").withConfiguration(triggerConfig).build());
        List<Condition> conditions = List.of(
                ModuleBuilder.createCondition().withId("ItemStateCondition" + random)
                        .withTypeUID("core.GenericCompareCondition").withConfiguration(condition1Config)
                        .withInputs(Map.of("input", triggerId + ".event")).build(),
                ModuleBuilder.createCondition().withId("ItemStateCondition" + (random + 1))
                        .withTypeUID("core.GenericCompareCondition").withConfiguration(condition2Config)
                        .withInputs(Map.of("input", triggerId + ".event")).build());

        List<Action> actions = List.of(ModuleBuilder.createAction().withId("ItemPostCommandAction" + random)
                .withTypeUID("core.ItemCommandAction").withConfiguration(actionConfig).build());

        Rule rule = RuleBuilder.create("myRule_" + random).withTriggers(triggers).withConditions(conditions)
                .withActions(actions).withName("RuleByJAVA_API" + random).withTags("myRule_" + random).build();
        logger.info("Rule created: {}", rule.getUID());

        ruleRegistry.add(rule);
        ruleEngine.setEnabled(rule.getUID(), true);

        // WAIT until Rule modules types are parsed and the rule becomes IDLE
        waitForAssert(() -> {
            assertThat(ruleRegistry.getAll().isEmpty(), is(false));
            Rule rule2 = ruleRegistry.get(rule.getUID());
            assertThat(rule2, is(notNullValue()));
            RuleStatus ruleStatus2 = ruleEngine.getStatusInfo(rule2.getUID()).getStatus();
            assertThat(ruleStatus2, is(RuleStatus.IDLE));
        }, 10000, 200);

        // TEST RULE

        EventPublisher eventPublisher = getService(EventPublisher.class);
        ItemRegistry itemRegistry = getService(ItemRegistry.class);
        SwitchItem myMotionItem = (SwitchItem) itemRegistry.getItem("myPresenceItem5");
        myMotionItem.setState(OnOffType.ON);

        EventSubscriber itemEventHandler = new EventSubscriber() {
            @Override
            public Set<String> getSubscribedEventTypes() {
                return Set.of(ItemCommandEvent.TYPE);
            }

            @Override
            public void receive(Event e) {
                logger.info("Event: {}", e.getTopic());
                if (e.getTopic().contains("myLampItem5")) {
                    itemEvent = e;
                }
            }
        };

        registerService(itemEventHandler);
        eventPublisher.post(ItemEventFactory.createStateEvent("myMotionItem5", OnOffType.ON));
        waitForAssert(() -> {
            assertThat(itemEvent, is(notNullValue()));
        }, 3000, 100);
        assertThat(itemEvent.getTopic(), is(equalTo("openhab/items/myLampItem5/command")));
        assertThat(((ItemCommandEvent) itemEvent).getItemCommand(), is(OnOffType.ON));
    }
}
