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

package com.elasticpath.tools.smcupgrader;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Collections;
import java.util.List;

import org.junit.jupiter.api.Test;

/**
 * Tests for {@link JournalRuleCode}.
 */
class JournalRuleCodeTest {
	@Test
	void suffixIsCodeInParentheses() {
		assertThat(JournalRuleCode.values()).extracting(JournalRuleCode::suffix)
				.containsExactly(" (R-DEL)", " (R-SAFE)", " (D-REPLACE)", " (D-DELETE)", " (D-READD)");
	}

	@Test
	void countsOnlyEntriesThatEndWithTheCode() {
		final List<String> fileChanges = List.of(
				"`a.txt`: replaced with theirs. (R-SAFE)",
				"`b.txt`: deleted. (R-DEL)",
				"`c (R-SAFE).txt`: deleted. (R-DEL)",
				"`d.txt`: no code.");

		assertThat(JournalRuleCode.R_SAFE.count(fileChanges)).isEqualTo(1);
		assertThat(JournalRuleCode.R_DEL.count(fileChanges)).isEqualTo(2);
		assertThat(JournalRuleCode.D_READD.count(fileChanges)).isZero();
		assertThat(JournalRuleCode.R_DEL.count(Collections.emptyList())).isZero();
	}
}
