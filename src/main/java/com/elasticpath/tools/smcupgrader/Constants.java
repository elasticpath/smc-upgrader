package com.elasticpath.tools.smcupgrader;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Application-wide constants.
 */
public final class Constants {

	/**
	 * The supported upstream repository URLs for fetching SMC release code.
	 */
	public static final List<String> UPSTREAM_REPO_URLS = Collections.unmodifiableList(Arrays.asList(
			"git@code.elasticpath.com:ep-commerce/ep-commerce.git",
			"https://code.elasticpath.com/ep-commerce/ep-commerce.git"
	));

	/**
	 * The file name for the upgrade plan.
	 */
	public static final String PLAN_FILE_NAME = "smc-upgrader-plan.md";

	/**
	 * The folder name for the upgrade journal, which holds one file for each step that ran.
	 */
	public static final String JOURNAL_DIR_NAME = "smc-upgrader-journal";

	/**
	 * The file name of the single-file upgrade journal that earlier versions of the tool wrote.
	 */
	public static final String LEGACY_JOURNAL_FILE_NAME = "smc-upgrader-journal.md";

	/**
	 * Determines whether a path is a file that smc-upgrader writes in the codebase being upgraded.
	 *
	 * @param path the repository-relative path, with / separators
	 * @return true if the path is the plan file, the legacy journal file or a file in the journal folder
	 */
	public static boolean isUpgraderFile(final String path) {
		return PLAN_FILE_NAME.equals(path) || LEGACY_JOURNAL_FILE_NAME.equals(path) || path.startsWith(JOURNAL_DIR_NAME + "/");
	}

	private Constants() {
		// Prevent instantiation
	}
}
