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
package org.openhab.core.automation.internal.module.factory;

import java.util.Collection;
import java.util.List;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.openhab.core.automation.Module;
import org.openhab.core.automation.Trigger;
import org.openhab.core.automation.handler.BaseModuleHandlerFactory;
import org.openhab.core.automation.handler.ModuleHandler;
import org.openhab.core.automation.handler.ModuleHandlerFactory;
import org.openhab.core.automation.internal.module.handler.RuleToolProvider;
import org.openhab.core.automation.internal.module.handler.ToolCallTriggerHandler;
import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Deactivate;
import org.osgi.service.component.annotations.Reference;

/**
 * The {@link ToolModuleHandlerFactory} creates the handlers of the trigger that makes a rule a tool.
 *
 * @author Dan Cunningham - Initial contribution
 */
@NonNullByDefault
@Component(service = ModuleHandlerFactory.class)
public class ToolModuleHandlerFactory extends BaseModuleHandlerFactory {

    private static final Collection<String> TYPES = List.of(ToolCallTriggerHandler.MODULE_TYPE_ID);

    private final RuleToolProvider ruleToolProvider;

    @Activate
    public ToolModuleHandlerFactory(final @Reference RuleToolProvider ruleToolProvider) {
        this.ruleToolProvider = ruleToolProvider;
    }

    @Override
    @Deactivate
    protected void deactivate() {
        super.deactivate();
    }

    @Override
    public Collection<String> getTypes() {
        return TYPES;
    }

    @Override
    protected @Nullable ModuleHandler internalCreate(Module module, String ruleUID) {
        if (module instanceof Trigger trigger && ToolCallTriggerHandler.MODULE_TYPE_ID.equals(module.getTypeUID())) {
            return new ToolCallTriggerHandler(trigger, ruleUID, ruleToolProvider);
        }
        return null;
    }
}
