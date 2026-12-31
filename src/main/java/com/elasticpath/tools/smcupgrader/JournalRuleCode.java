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

import java.util.List;

/**
 * Codes that identify the rule behind a file change in the upgrade journal.
 */
public enum JournalRuleCode {
	/** Conflict resolution: the target release deleted the file. */
	R_DEL("R-DEL"),
	/** Conflict resolution: our version matches a known older platform version. */
	R_SAFE("R-SAFE"),
	/** Outdated platform file: replaced with the target release version. */
	D_REPLACE("D-REPLACE"),
	/** Outdated platform file: deleted because the target release does not have it. */
	D_DELETE("D-DELETE"),
	/** Outdated platform file: restored because it was missing locally. */
	D_READD("D-READD");

	private final String code;

	JournalRuleCode(final String code) {
		this.code = code;
	}

	public String getCode() {
		return code;
	}

	/**
	 * Returns the text that ends each file change made by this rule.
	 *
	 * @return the code in parentheses, with a leading space
	 */
	public String suffix() {
		return " (" + code + ")";
	}

	/**
	 * Counts the file changes made by this rule.
	 *
	 * @param fileChanges the file change bullets
	 * @return the number of bullets that end with {@link #suffix()}
	 */
	public long count(final List<String> fileChanges) {
		return fileChanges.stream().filter(fileChange -> fileChange.endsWith(suffix())).count();
	}
}
