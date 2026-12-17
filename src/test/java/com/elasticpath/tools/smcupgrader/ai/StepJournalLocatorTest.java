/*	Copyright 2026 Elastic Path Software Inc.

	Licensed under the Apache License, Version 2.0 (the "License");
	you may not use this file except in compliance with the License.
	You may obtain a copy of the License at

	http://www.apache.org/licenses/LICENSE-2.0

	Unless required by applicable law or agreed to in writing, software
	distributed under the License is distributed on an "AS IS" BASIS,
	WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
	See the License for the specific language governing permissions and
	limitations under the License.
*/

package com.elasticpath.tools.smcupgrader.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

import com.elasticpath.tools.smcupgrader.ai.config.AiPlanStep;

/**
 * Tests for {@link StepJournalLocator}.
 */
class StepJournalLocatorTest {

	@Test
	void numbersStepsFromOneInEachVersionTransition() {
		final PlanDocument plan = plan("8.5.x", "8.7.x");
		final AiPlanStep merge86 = addStep(plan, "Git merge from 8.5.x to 8.6.x", "8.6.x");
		final AiPlanStep compile86 = addStep(plan, "Resolve all compilation issues", "8.6.x");
		final AiPlanStep merge87 = addStep(plan, "Git merge from 8.6.x to 8.7.x", "8.7.x");
		final AiPlanStep compile87 = addStep(plan, "Resolve all compilation issues", "8.7.x");

		assertThat(StepJournalLocator.relativePath(plan, merge86))
				.isEqualTo("smc-upgrader-journal/8.5.x-to-8.6.x/001-git-merge-from-8-5-x-to-8-6-x.md");
		assertThat(StepJournalLocator.relativePath(plan, compile86))
				.isEqualTo("smc-upgrader-journal/8.5.x-to-8.6.x/002-resolve-all-compilation-issues.md");
		assertThat(StepJournalLocator.relativePath(plan, merge87))
				.isEqualTo("smc-upgrader-journal/8.6.x-to-8.7.x/001-git-merge-from-8-6-x-to-8-7-x.md");
		assertThat(StepJournalLocator.relativePath(plan, compile87))
				.isEqualTo("smc-upgrader-journal/8.6.x-to-8.7.x/002-resolve-all-compilation-issues.md");
	}

	@Test
	void patchConsumptionPlanUsesSameVersionOnBothSides() {
		final PlanDocument plan = plan("8.7.x", "8.7.x");
		addStep(plan, "Git merge from 8.7.x to 8.7.x", "8.7.x");
		final AiPlanStep compile = addStep(plan, "Resolve all compilation issues", "8.7.x");

		assertThat(StepJournalLocator.relativePath(plan, compile))
				.isEqualTo("smc-upgrader-journal/8.7.x-to-8.7.x/002-resolve-all-compilation-issues.md");
	}

	@Test
	void stepWithBlankVersionStaysInCurrentTransition() {
		final PlanDocument plan = plan("8.5.x", "8.7.x");
		addStep(plan, "Git merge from 8.5.x to 8.6.x", "8.6.x");
		final AiPlanStep manual = addStep(plan, "Manual check", " ");
		final AiPlanStep merge87 = addStep(plan, "Git merge from 8.6.x to 8.7.x", "8.7.x");

		assertThat(StepJournalLocator.relativePath(plan, manual))
				.isEqualTo("smc-upgrader-journal/8.5.x-to-8.6.x/002-manual-check.md");
		assertThat(StepJournalLocator.relativePath(plan, merge87))
				.isEqualTo("smc-upgrader-journal/8.6.x-to-8.7.x/001-git-merge-from-8-6-x-to-8-7-x.md");
	}

	@Test
	void firstStepWithoutVersionUsesPlanVersions() {
		final PlanDocument plan = plan("8.5.x", "8.6.x");
		final AiPlanStep manual = addStep(plan, "Manual check", null);

		assertThat(StepJournalLocator.relativePath(plan, manual))
				.isEqualTo("smc-upgrader-journal/8.5.x-to-8.6.x/001-manual-check.md");
	}

	@Test
	void firstStepWithoutVersionJoinsFirstTransition() {
		final PlanDocument plan = plan("8.5.x", "8.7.x");
		final AiPlanStep manual = addStep(plan, "Manual check", null);
		final AiPlanStep merge86 = addStep(plan, "Git merge from 8.5.x to 8.6.x", "8.6.x");

		assertThat(StepJournalLocator.relativePath(plan, manual))
				.isEqualTo("smc-upgrader-journal/8.5.x-to-8.6.x/001-manual-check.md");
		assertThat(StepJournalLocator.relativePath(plan, merge86))
				.isEqualTo("smc-upgrader-journal/8.5.x-to-8.6.x/002-git-merge-from-8-5-x-to-8-6-x.md");
	}

	@Test
	void slugReplacesEachRunOfOtherCharactersAndTrimsDashes() {
		final PlanDocument plan = plan("8.6.x", "8.7.x");
		final AiPlanStep step = addStep(plan, "  Run ast-grep recipes (8.7.x) & check: POM.xml!  ", "8.7.x");

		assertThat(StepJournalLocator.relativePath(plan, step))
				.isEqualTo("smc-upgrader-journal/8.6.x-to-8.7.x/001-run-ast-grep-recipes-8-7-x-check-pom-xml.md");
	}

	@Test
	void slugIsTruncatedToEightyCharactersWithoutTrailingDash() {
		final PlanDocument plan = plan("8.6.x", "8.7.x");
		final String seventyNineLetters = "a".repeat(79);
		final AiPlanStep step = addStep(plan, seventyNineLetters + " bcdef", "8.7.x");

		assertThat(StepJournalLocator.relativePath(plan, step))
				.isEqualTo("smc-upgrader-journal/8.6.x-to-8.7.x/001-" + seventyNineLetters + ".md");
	}

	@Test
	void stepOutsidePlanIsRejected() {
		final PlanDocument plan = plan("8.6.x", "8.7.x");
		addStep(plan, "Git merge from 8.6.x to 8.7.x", "8.7.x");
		final AiPlanStep other = new AiPlanStep();
		other.setTitle("Git merge from 8.6.x to 8.7.x");
		other.setVersion("8.7.x");

		assertThatThrownBy(() -> StepJournalLocator.relativePath(plan, other))
				.isInstanceOf(IllegalArgumentException.class);
	}

	private static PlanDocument plan(final String fromVersion, final String toVersion) {
		final PlanDocument plan = new PlanDocument();
		plan.setFromVersion(fromVersion);
		plan.setToVersion(toVersion);
		return plan;
	}

	private static AiPlanStep addStep(final PlanDocument plan, final String title, final String version) {
		final AiPlanStep step = new AiPlanStep();
		step.setTitle(title);
		step.setVersion(version);
		plan.addStep(step);
		return step;
	}
}
