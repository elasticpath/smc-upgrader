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

import java.io.File;
import java.io.IOException;
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.elasticpath.tools.smcupgrader.UpgradeReport;

/**
 * Writes a run of the Git merge step to the step's journal file, with one file change group for each merge phase.
 */
public class MergeJournalWriter {
	private final StepJournalWriter stepJournalWriter;

	/**
	 * Constructor.
	 *
	 * @param workingDir the directory that contains the journal
	 * @param clock      the clock used for run timestamps
	 */
	public MergeJournalWriter(final File workingDir, final Clock clock) {
		this.stepJournalWriter = new StepJournalWriter(workingDir, clock);
	}

	/**
	 * Appends a run section to the step's journal file.
	 *
	 * @param journalPath    the journal file path of the step, relative to the working directory
	 * @param stepTitle      the step title
	 * @param report         the report of what the step did, or null if the step failed
	 * @param failureMessage the error message if the step failed, or null
	 * @throws IOException if the journal cannot be read or written
	 */
	public void write(final String journalPath, final String stepTitle, final UpgradeReport report, final String failureMessage)
			throws IOException {
		final Map<String, List<String>> groups = new LinkedHashMap<>();
		if (report != null) {
			groups.put("Git merge", report.getMergeFileChanges());
			groups.put("Deterministic conflict resolution", report.getConflictResolutionFileChanges());
			groups.put("Outdated platform files", report.getOutdatedPlatformFileChanges());
		}
		stepJournalWriter.write(journalPath, stepTitle, summary(report, failureMessage), groups);
	}

	private static String summary(final UpgradeReport report, final String failureMessage) {
		if (failureMessage != null) {
			return "The merge step failed: " + failureMessage;
		}
		final StringBuilder summary = new StringBuilder();
		summary.append("Current version ").append(report.getCurrentVersion()).append(". ");
		if (report.getTargetBranch() != null) {
			summary.append("Target branch ").append(report.getTargetBranch());
			if (report.getTargetCommitId() != null) {
				summary.append(" at commit ").append(report.getTargetCommitId());
			}
			summary.append(". ");
		}
		summary.append(String.format("Git merged %d file(s) without a conflict and found %d conflict(s). ",
				report.getCleanMergeCount(), report.getConflictCount()));
		summary.append(String.format("Deterministic conflict resolution changed %d file(s). Outdated platform files changed %d file(s).",
				report.getConflictPassChangeCount(), report.getDiffPassChangeCount()));
		return summary.toString();
	}
}
