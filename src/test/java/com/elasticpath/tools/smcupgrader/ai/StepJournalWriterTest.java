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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Tests for {@link StepJournalWriter}.
 */
class StepJournalWriterTest {
	private static final String TITLE = "Git merge from 8.5.x to 8.6.x";
	private static final String JOURNAL_PATH = "smc-upgrader-journal/8.5.x-to-8.6.x/001-git-merge-from-8-5-x-to-8-6-x.md";

	@TempDir
	File tempDir;

	private StepJournalWriter writer;

	@BeforeEach
	void setUp() {
		writer = new StepJournalWriter(tempDir, Clock.fixed(Instant.parse("2026-11-06T14:32:00Z"), ZoneOffset.UTC));
	}

	@Test
	void firstRunCreatesFoldersAndFileWithTitleAndRunSection() throws IOException {
		writer.write(JOURNAL_PATH, TITLE, "The summary.", groups());

		assertThat(readJournal()).isEqualTo("# Git merge from 8.5.x to 8.6.x\n"
				+ "\n"
				+ "## Run 2026-11-06 14:32\n"
				+ "\n"
				+ "The summary.\n"
				+ "\n"
				+ "### Second\n"
				+ "\n"
				+ "- b\n"
				+ "- c\n"
				+ "\n"
				+ "### First\n"
				+ "\n"
				+ "- a\n");
	}

	@Test
	void writesNoFilesChangedWhenAllGroupsAreEmpty() throws IOException {
		final Map<String, List<String>> groups = new LinkedHashMap<>();
		groups.put("Empty", Collections.emptyList());

		writer.write(JOURNAL_PATH, TITLE, "The summary.", groups);

		assertThat(readJournal()).endsWith("The summary.\n\nNo files changed.\n").doesNotContain("Empty");
	}

	@Test
	void writesNoFilesChangedWhenThereAreNoGroups() throws IOException {
		writer.write(JOURNAL_PATH, TITLE, "The summary.", Collections.emptyMap());

		assertThat(readJournal()).endsWith("The summary.\n\nNo files changed.\n");
	}

	@Test
	void rerunAppendsRunSectionWithSameHeadingLevelsAndKeepsEarlierRun() throws IOException {
		writer.write(JOURNAL_PATH, TITLE, "The summary.", groups());
		final String before = readJournal();

		writer.write(JOURNAL_PATH, TITLE, "The second summary.", groups());

		final String after = readJournal();
		assertThat(after).startsWith(before);
		assertThat(after.substring(before.length())).isEqualTo("\n## Run 2026-11-06 14:32\n"
				+ "\n"
				+ "The second summary.\n"
				+ "\n"
				+ "### Second\n"
				+ "\n"
				+ "- b\n"
				+ "- c\n"
				+ "\n"
				+ "### First\n"
				+ "\n"
				+ "- a\n");
		assertThat(after).containsOnlyOnce("# " + TITLE + "\n");
	}

	@Test
	void appendsBlankLineAfterJournalWithoutTrailingNewline() throws IOException {
		Files.createDirectories(journalPath().getParent());
		Files.write(journalPath(), ("# " + TITLE + "\n\n## Run 2026-11-06 10:00\n\nLLM notes.").getBytes(StandardCharsets.UTF_8));

		writer.write(JOURNAL_PATH, TITLE, "The summary.", groups());

		assertThat(readJournal()).startsWith("# " + TITLE + "\n\n## Run 2026-11-06 10:00\n\nLLM notes.\n\n## Run 2026-11-06 14:32\n")
				.containsOnlyOnce("# " + TITLE + "\n");
	}

	@Test
	void rerunOnOldFormatJournalAppendsNewFormatRunAndKeepsEarlierRun() throws IOException {
		final String oldFormat = "# " + TITLE + "\n\n## Run 2026-11-06 10:00\n\n### Goal\n\nThe goal.\n\n### Evidence\n\nThe evidence.\n\n"
				+ "### Decisions and file changes\n\n#### First\n\n- a\n";
		Files.createDirectories(journalPath().getParent());
		Files.write(journalPath(), oldFormat.getBytes(StandardCharsets.UTF_8));

		writer.write(JOURNAL_PATH, TITLE, "The summary.", groups());

		assertThat(readJournal()).isEqualTo(oldFormat
				+ "\n## Run 2026-11-06 14:32\n\nThe summary.\n\n### Second\n\n- b\n- c\n\n### First\n\n- a\n");
	}

	private static Map<String, List<String>> groups() {
		final Map<String, List<String>> groups = new LinkedHashMap<>();
		groups.put("Empty", Collections.emptyList());
		groups.put("Second", Arrays.asList("b", "c"));
		groups.put("First", Collections.singletonList("a"));
		return groups;
	}

	private Path journalPath() {
		return tempDir.toPath().resolve(JOURNAL_PATH);
	}

	private String readJournal() throws IOException {
		return new String(Files.readAllBytes(journalPath()), StandardCharsets.UTF_8);
	}
}
