package com.elasticpath.tools.smcupgrader.ai;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.Collections;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.elasticpath.tools.smcupgrader.UpgradeReport;

/**
 * Tests for {@link MergeJournalWriter}.
 */
class MergeJournalWriterTest {
	private static final String TITLE = "Git merge from 8.5.x to 8.6.x";
	private static final String JOURNAL_PATH = "smc-upgrader-journal/8.5.x-to-8.6.x/001-git-merge-from-8-5-x-to-8-6-x.md";

	@TempDir
	File tempDir;

	private MergeJournalWriter writer;

	@BeforeEach
	void setUp() {
		writer = new MergeJournalWriter(tempDir, Clock.fixed(Instant.parse("2026-11-06T14:32:00Z"), ZoneOffset.UTC));
	}

	@Test
	void writesRunWithPhaseSubsectionsInOrder() throws IOException {
		writer.write(JOURNAL_PATH, TITLE, report(), null);

		assertThat(readJournal()).isEqualTo("# Git merge from 8.5.x to 8.6.x\n"
				+ "\n"
				+ "## Run 2026-11-06 14:32\n"
				+ "\n"
				+ "### Goal\n"
				+ "\n"
				+ "Merge the smc-upgrades/release/8.6.x branch and resolve the conflicts and differences that are safe to resolve "
				+ "automatically.\n"
				+ "\n"
				+ "### Evidence\n"
				+ "\n"
				+ "Current version 8.5.x. Target branch smc-upgrades/release/8.6.x at commit abc123. Git merged 3 file(s) without "
				+ "a conflict and found 2 conflict(s). Deterministic conflict resolution changed 2 file(s) (R-DEL: 1, R-SAFE: 1). "
				+ "Outdated platform files changed 3 file(s) (D-REPLACE: 2, D-DELETE: 1, D-READD: 0).\n"
				+ "\n"
				+ "### Decisions and file changes\n"
				+ "\n"
				+ "#### Git merge\n"
				+ "\n"
				+ "- `a.txt`: replaced with theirs because it had no local changes.\n"
				+ "- `b.txt`: conflict markers added because local and upstream changes overlap.\n"
				+ "\n"
				+ "#### Deterministic conflict resolution\n"
				+ "\n"
				+ "- `b.txt`: replaced with theirs because it matches an upstream commit. (R-SAFE)\n"
				+ "- `d.txt`: deleted because the target release deleted it. (R-DEL)\n"
				+ "\n"
				+ "#### Outdated platform files\n"
				+ "\n"
				+ "- `c.txt`: replaced with theirs because it was out of date. (D-REPLACE)\n"
				+ "- `e.txt`: replaced with theirs because it was out of date. (D-REPLACE)\n"
				+ "- `f.txt`: deleted because it was out of date. (D-DELETE)\n");
	}

	@Test
	void omitsPhaseWithoutChanges() throws IOException {
		final UpgradeReport report = new UpgradeReport();
		report.setCurrentVersion("8.5.x");
		report.addOutdatedPlatformFileChanges(Collections.singletonList(UpgradeReport.fileChange("c.txt", "out of date.")));

		writer.write(JOURNAL_PATH, TITLE, report, null);

		assertThat(readJournal())
				.endsWith("### Decisions and file changes\n\n#### Outdated platform files\n\n- `c.txt`: out of date.\n")
				.doesNotContain("#### Git merge")
				.doesNotContain("#### Deterministic conflict resolution");
	}

	@Test
	void writesNoFilesChangedWhenNoPhaseChangedFiles() throws IOException {
		final UpgradeReport report = new UpgradeReport();
		report.setCurrentVersion("8.5.x");

		writer.write(JOURNAL_PATH, TITLE, report, null);

		assertThat(readJournal())
				.contains("Deterministic conflict resolution changed 0 file(s) (R-DEL: 0, R-SAFE: 0). "
						+ "Outdated platform files changed 0 file(s) (D-REPLACE: 0, D-DELETE: 0, D-READD: 0).\n")
				.endsWith("### Decisions and file changes\n\nNo files changed.\n");
	}

	@Test
	void rerunAppendsRunWithPhaseSubsectionsAtSameLevel() throws IOException {
		writer.write(JOURNAL_PATH, TITLE, report(), null);
		final String before = readJournal();

		writer.write(JOURNAL_PATH, TITLE, report(), null);

		assertThat(readJournal().substring(before.length()))
				.startsWith("\n## Run 2026-11-06 14:32\n\n### Goal\n")
				.contains("### Decisions and file changes\n\n#### Git merge\n")
				.contains("\n#### Deterministic conflict resolution\n")
				.contains("\n#### Outdated platform files\n");
	}

	@Test
	void failureIsRecordedInEvidence() throws IOException {
		writer.write(JOURNAL_PATH, TITLE, null, "No release branch for version 8.6.x found in remote repository.");

		assertThat(readJournal())
				.contains("Merge the target release branch")
				.contains("### Evidence\n\nThe merge step failed: No release branch for version 8.6.x found in remote repository.\n")
				.endsWith("### Decisions and file changes\n\nNo files changed.\n");
	}

	private static UpgradeReport report() {
		final UpgradeReport report = new UpgradeReport();
		report.setCurrentVersion("8.5.x");
		report.setTargetBranch("smc-upgrades/release/8.6.x");
		report.setTargetCommitId("abc123");
		report.setCleanMergeCount(3);
		report.setConflictCount(2);
		report.setConflictPassChangeCount(2);
		report.setDiffPassChangeCount(3);
		report.addMergeFileChanges(Arrays.asList(
				UpgradeReport.fileChange("a.txt", "replaced with theirs because it had no local changes."),
				UpgradeReport.fileChange("b.txt", "conflict markers added because local and upstream changes overlap.")));
		report.addConflictResolutionFileChanges(Arrays.asList(
				UpgradeReport.fileChange("b.txt", "replaced with theirs because it matches an upstream commit. (R-SAFE)"),
				UpgradeReport.fileChange("d.txt", "deleted because the target release deleted it. (R-DEL)")));
		report.addOutdatedPlatformFileChanges(Arrays.asList(
				UpgradeReport.fileChange("c.txt", "replaced with theirs because it was out of date. (D-REPLACE)"),
				UpgradeReport.fileChange("e.txt", "replaced with theirs because it was out of date. (D-REPLACE)"),
				UpgradeReport.fileChange("f.txt", "deleted because it was out of date. (D-DELETE)")));
		return report;
	}

	private Path journalPath() {
		return tempDir.toPath().resolve(JOURNAL_PATH);
	}

	private String readJournal() throws IOException {
		return new String(Files.readAllBytes(journalPath()), StandardCharsets.UTF_8);
	}
}
