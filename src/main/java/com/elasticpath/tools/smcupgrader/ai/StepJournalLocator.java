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

import java.util.Locale;

import com.elasticpath.tools.smcupgrader.Constants;
import com.elasticpath.tools.smcupgrader.ai.config.AiPlanStep;

/**
 * Computes the journal file of a plan step: one folder for each version transition, one file for each step.
 */
public final class StepJournalLocator {
	private static final int MAX_SLUG_LENGTH = 80;

	private StepJournalLocator() {
		// Prevent instantiation
	}

	/**
	 * Computes the journal file path of a step.
	 *
	 * @param plan the plan that contains the step
	 * @param step the step, which must be an element of {@link PlanDocument#getSteps()}
	 * @return the journal file path of the step, relative to the working directory, with / separators
	 */
	public static String relativePath(final PlanDocument plan, final AiPlanStep step) {
		String fromVersion = plan.getFromVersion();
		String toVersion = plan.getSteps().stream()
				.map(AiPlanStep::getVersion)
				.filter(version -> !isBlank(version))
				.findFirst()
				.orElse(plan.getToVersion());
		int number = 0;
		for (AiPlanStep candidate : plan.getSteps()) {
			final String version = candidate.getVersion();
			if (!isBlank(version) && !version.equals(toVersion)) {
				fromVersion = toVersion;
				toVersion = version;
				number = 0;
			}
			number++;
			if (candidate == step) {
				return Constants.JOURNAL_DIR_NAME + "/" + fromVersion + "-to-" + toVersion + "/"
						+ String.format("%03d", number) + "-" + slug(step.getTitle()) + ".md";
			}
		}
		throw new IllegalArgumentException("The step is not in the plan: " + step.getTitle());
	}

	private static String slug(final String title) {
		final String slug = title.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("^-|-$", "");
		return slug.length() <= MAX_SLUG_LENGTH ? slug : slug.substring(0, MAX_SLUG_LENGTH).replaceAll("-$", "");
	}

	private static boolean isBlank(final String value) {
		return value == null || value.trim().isEmpty();
	}
}
