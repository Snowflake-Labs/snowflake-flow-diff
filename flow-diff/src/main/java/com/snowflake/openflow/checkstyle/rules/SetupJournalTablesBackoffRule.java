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
import java.util.List;
import java.util.Set;

public class SetupJournalTablesBackoffRule implements CheckstyleRule {

    private static final String SETUP_JOURNAL_TABLES_TYPE = "com.snowflake.openflow.runtime.processors.database.SetupJournalTables";
    private static final String RETRY_RELATIONSHIP = "retry";
    private static final String REQUIRED_BACKOFF_MECHANISM = "YIELD_PROCESSOR";

    @Override
    public List<String> check(final FlowSnapshotContainer previousFlowSnapshotContainer,
            final FlowSnapshotContainer currentFlowSnapshotContainer,
            final String flowName,
            final RuleConfig config) {
        final VersionedProcessGroup rootProcessGroup = currentFlowSnapshotContainer.getFlowSnapshot().getFlowContents();
        return checkBackoff(rootProcessGroup, config, flowName);
    }

    private List<String> checkBackoff(final VersionedProcessGroup processGroup, final RuleConfig ruleConfig, final String flowName) {
        final List<String> violations = new ArrayList<>();

        for (final VersionedProcessGroup childGroup : processGroup.getProcessGroups()) {
            violations.addAll(checkBackoff(childGroup, ruleConfig, flowName));
        }

        for (final VersionedProcessor processor : processGroup.getProcessors()) {
            if (!SETUP_JOURNAL_TABLES_TYPE.equals(processor.getType())) {
                continue;
            }

            final Set<String> retriedRelationships = processor.getRetriedRelationships();
            if (retriedRelationships == null || !retriedRelationships.contains(RETRY_RELATIONSHIP)) {
                continue;
            }

            final String backoffMechanism = processor.getBackoffMechanism();
            if (REQUIRED_BACKOFF_MECHANISM.equals(backoffMechanism)) {
                continue;
            }

            if (ruleConfig != null && ruleConfig.isComponentExcluded(flowName, processor.getIdentifier())) {
                continue;
            }

            violations.add("Processor named `" + processor.getName() + "` (id: `" + processor.getIdentifier() + "`) retries the `" + RETRY_RELATIONSHIP
                    + "` relationship with backoff mechanism `" + backoffMechanism + "`. It must use `" + REQUIRED_BACKOFF_MECHANISM
                    + "` so that a failed FlowFile keeps its position in the queue and the order of FlowFiles for the same table is preserved.");
        }

        return violations;
    }

}
