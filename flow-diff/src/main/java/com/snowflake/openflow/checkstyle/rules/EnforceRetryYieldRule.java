/*
 * Copyright 2026 Snowflake Inc.
 * SPDX-License-Identifier: Apache-2.0
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.snowflake.openflow.checkstyle.rules;

import com.snowflake.openflow.checkstyle.CheckstyleRule;
import com.snowflake.openflow.checkstyle.CheckstyleRulesConfig.RuleConfig;
import org.apache.nifi.flow.VersionedProcessGroup;
import org.apache.nifi.flow.VersionedProcessor;
import org.apache.nifi.registry.flow.FlowSnapshotContainer;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

public class EnforceRetryYieldRule implements CheckstyleRule {

    private static final String PROCESSOR_TYPES_PARAMETER = "processorTypes";
    private static final String PROCESSOR_IDS_PARAMETER = "processorIds";
    private static final String RELATIONSHIPS_PARAMETER = "relationships";
    private static final String YIELD_PROCESSOR = "YIELD_PROCESSOR";

    @Override
    public List<String> check(final FlowSnapshotContainer previousFlowSnapshotContainer,
            final FlowSnapshotContainer currentFlowSnapshotContainer,
            final String flowName,
            final RuleConfig config) {
        final Set<String> processorTypes = getParameter(config, flowName, PROCESSOR_TYPES_PARAMETER);
        final Set<String> processorIds = getParameter(config, flowName, PROCESSOR_IDS_PARAMETER);

        if (processorTypes.isEmpty() && processorIds.isEmpty()) {
            return List.of();
        }

        final Set<String> relationships = getParameter(config, flowName, RELATIONSHIPS_PARAMETER);
        final VersionedProcessGroup rootProcessGroup = currentFlowSnapshotContainer.getFlowSnapshot().getFlowContents();
        return checkRetryYield(rootProcessGroup, processorTypes, processorIds, relationships, flowName, config);
    }

    private List<String> checkRetryYield(final VersionedProcessGroup processGroup,
            final Set<String> processorTypes,
            final Set<String> processorIds,
            final Set<String> relationships,
            final String flowName,
            final RuleConfig ruleConfig) {
        final List<String> violations = new ArrayList<>();

        for (final VersionedProcessGroup childGroup : processGroup.getProcessGroups()) {
            violations.addAll(checkRetryYield(childGroup, processorTypes, processorIds, relationships, flowName, ruleConfig));
        }

        for (final VersionedProcessor processor : processGroup.getProcessors()) {
            if (!processorTypes.contains(processor.getType()) && !processorIds.contains(processor.getIdentifier())) {
                continue;
            }

            final Set<String> retriedRelationships = new TreeSet<>(processor.getRetriedRelationships() == null ? Set.of() : processor.getRetriedRelationships());
            if (!relationships.isEmpty()) {
                retriedRelationships.retainAll(relationships);
            }

            if (retriedRelationships.isEmpty() || YIELD_PROCESSOR.equals(processor.getBackoffMechanism())) {
                continue;
            }

            if (ruleConfig != null && ruleConfig.isComponentExcluded(flowName, processor.getIdentifier())) {
                continue;
            }

            violations.add("Processor named `" + processor.getName() + "` of type `" + processor.getType() + "` (id: `" + processor.getIdentifier()
                    + "`) retries relationship(s) `" + retriedRelationships + "` with backoff mechanism `" + processor.getBackoffMechanism()
                    + "` but should use `" + YIELD_PROCESSOR + "` so that a retried FlowFile keeps its position in the queue");
        }

        return violations;
    }

    private Set<String> getParameter(final RuleConfig config, final String flowName, final String parameterName) {
        Object value = null;

        if (config != null && config.parameters() != null) {
            value = config.parameters().get(parameterName);
        }

        if (config != null && config.overrides() != null) {
            for (final Map.Entry<String, Map<String, Object>> entry : config.overrides().entrySet()) {
                if (flowName != null && flowName.matches(entry.getKey()) && entry.getValue().get(parameterName) != null) {
                    value = entry.getValue().get(parameterName);
                }
            }
        }

        if (value == null) {
            return Set.of();
        }

        final Collection<?> values = value instanceof Collection<?> collection ? collection : Arrays.asList(value.toString().split(","));
        return values.stream()
                .map(Object::toString)
                .map(String::trim)
                .filter(item -> !item.isEmpty())
                .collect(Collectors.toSet());
    }

}
