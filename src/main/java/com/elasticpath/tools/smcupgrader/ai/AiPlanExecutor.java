/*	Copyright 2025 Elastic Path Software Inc.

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

import java.io.Console;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Scanner;
import java.util.stream.Collectors;

import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.storage.file.FileRepositoryBuilder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.elasticpath.tools.smcupgrader.Constants;
import com.elasticpath.tools.smcupgrader.GitClient;
import com.elasticpath.tools.smcupgrader.ShellCommand;
import com.elasticpath.tools.smcupgrader.UpgradeController;
import com.elasticpath.tools.smcupgrader.UpgradeReport;
import com.elasticpath.tools.smcupgrader.astgrep.AstGrepExecutor;
import com.elasticpath.tools.smcupgrader.astgrep.RecipeReport;
import com.elasticpath.tools.smcupgrader.impl.GitClientImpl;

import com.elasticpath.tools.smcupgrader.ai.config.AiAssistConfigModel;
import com.elasticpath.tools.smcupgrader.ai.config.AiPlanStep;
import com.elasticpath.tools.smcupgrader.ai.config.LlmConfig;
import com.elasticpath.tools.smcupgrader.ai.config.StatusEnum;
import com.elasticpath.tools.smcupgrader.ai.config.ToolTypeEnum;

/**
 * Executes upgrade plan steps.
 */
public class AiPlanExecutor {
	private static final Logger LOGGER = LoggerFactory.getLogger(AiPlanExecutor.class);

	private static final String SCOPE_INSTRUCTION_FORMAT = "Work only on this step: \"%s\". Anything needed to follow the "
			+ "instructions above or to make this step's validation command succeed is part of this step, even if a later step "
			+ "covers similar work. When this step is complete, stop and report the result to the operator. Do not run builds or "
			+ "tests that this step does not require, and do not look for more problems to fix.";

	private static final String LATER_STEPS_FORMAT = " Later steps cover the following work, so do not start it now: %s.";

	private static final String JOURNAL_INSTRUCTION_FORMAT = "Keep an upgrade log for code reviewers in the file %1$s in the "
			+ "current directory. If the file does not exist, create it and its parent folders, and start it with the heading "
			+ "\"# %2$s\". Add a section with the heading \"## Run <current date and time>\" at the end of the file. "
			+ "Under that section, use these subsection headings at level 3, once each, in this order: Goal, Evidence, "
			+ "Assumptions, Decisions and file changes, Open items for human review. "
			+ "Under each heading, write one bullet per problem, numbered in the order you found it, for example "
			+ "\"Problem 3: ep-cortex-repositories\". "
			+ "For each problem, record the module, the exact error with file and line, the platform file you compared it with, "
			+ "the fix, the assumptions that a reviewer must check, and the alternatives you rejected. "
			+ "Insert each entry under the matching heading as soon as you make the change, so that the log is complete if the "
			+ "step stops early. "
			+ "Never rewrite, merge, shorten or delete an entry after you write it, including at the end of the step. "
			+ "Record every problem in full. Do not summarize earlier problems to shorten the section. "
			+ "Write facts and conclusions, not a record of your thought process. "
			+ "If there are no open items, write \"None\" under that heading. "
			+ "Never edit or delete earlier runs in this file, and never edit other files in " + Constants.JOURNAL_DIR_NAME + ". "
			+ "Do not commit %1$s to Git.";

	private final File workingDir;
	private final UpgradeController upgradeController;
	private final GitClient gitClient;
	private final boolean cliSkipPermissions;
	private final LlmConfig llmConfig;
	private final ShellCommand shellCommand = new ShellCommand();
	private String testChoice; // For testing only - bypasses interactive prompt

	/**
	 * Constructor.
	 *
	 * @param workingDir the working directory
	 */
	public AiPlanExecutor(final File workingDir) {
		this(workingDir, false);
	}

	/**
	 * Constructor.
	 *
	 * @param workingDir         the working directory
	 * @param cliSkipPermissions whether skip permissions was specified on command line
	 */
	public AiPlanExecutor(final File workingDir, final boolean cliSkipPermissions) {
		this.workingDir = workingDir;
		this.cliSkipPermissions = cliSkipPermissions;
		this.llmConfig = LlmConfig.load();
		this.upgradeController = new UpgradeController(workingDir);
		this.gitClient = createGitClient(workingDir);
	}

	/**
	 * Package-private constructor for testing.
	 *
	 * @param workingDir     the working directory
	 * @param gitClient      the git client (for testing)
	 */
	AiPlanExecutor(final File workingDir, final GitClient gitClient) {
		this(workingDir, gitClient, new UpgradeController(workingDir));
	}

	/**
	 * Package-private constructor for testing.
	 *
	 * @param workingDir        the working directory
	 * @param gitClient         the git client (for testing)
	 * @param upgradeController the upgrade controller (for testing)
	 */
	AiPlanExecutor(final File workingDir, final GitClient gitClient, final UpgradeController upgradeController) {
		this.workingDir = workingDir;
		this.cliSkipPermissions = false;
		this.llmConfig = LlmConfig.load();
		this.upgradeController = upgradeController;
		this.gitClient = gitClient;
	}

	/**
	 * Execute the next step in the plan.
	 *
	 * @return true if a step was executed, false if all steps are complete
	 * @throws IOException if an error occurs
	 */
	public boolean executeNextStep() throws IOException {
		File planFile = new File(workingDir, Constants.PLAN_FILE_NAME);

		if (!planFile.exists()) {
			LOGGER.error("No upgrade plan found at: {}", planFile.getAbsolutePath());
			LOGGER.error("Run 'smc-upgrader --ai:start <version>' to generate a plan first.");
			return false;
		}

		LOGGER.info("Reading plan from: {}", planFile.getAbsolutePath());
		LOGGER.info("");

		// Parse the plan
		PlanDocument plan = MarkdownParser.parsePlanFile(planFile);

		// Determine if we should skip permissions (CLI flag OR plan file flag)
		boolean skipPermissions = cliSkipPermissions || plan.isSkipPermissions();

		// Show all steps with completion status
		displayStepList(plan);

		// Check if there's already a step in progress
		AiPlanStep inProgressStep = plan.findInProgressStep();
		AiPlanStep nextStep;
		boolean showMenu;

		if (inProgressStep != null) {
			// There's a step already in progress, use it and show the menu
			nextStep = inProgressStep;
			showMenu = true;
		} else {
			// No step in progress, find the next not-started step
			nextStep = plan.findNextIncompleteStep();

			if (nextStep == null) {
				LOGGER.info("All steps complete! Upgrade finished.");
				LOGGER.info("");
				LOGGER.info("Completed {} of {} steps.", plan.countCompletedSteps(), plan.getTotalSteps());
				return false;
			}

			// Mark it as in progress
			nextStep.setStatus(StatusEnum.IN_PROGRESS);

			// Save the plan and commit
			savePlan(planFile, plan, nextStep, false);

			// Execute directly without showing the menu
			showMenu = false;
		}

		final String journalPath = StepJournalLocator.relativePath(plan, nextStep);

		// Show next step info
		LOGGER.info("Next step: {}", nextStep.getTitle());
		LOGGER.info("  Tool: {}", nextStep.getTool());
		if (nextStep.hasValidationCommand()) {
			LOGGER.info("  Validation command: {}", nextStep.getValidationCommand());
		}
		LOGGER.info("");

		// Handle user choice or execute directly
		boolean stepCompleted = false;

		if (showMenu) {
			// Show menu and get user choice
			String choice = promptUserChoice(nextStep);

			switch (choice.toUpperCase()) {
				case "E":
					// Execute the step
					stepCompleted = executeStepByToolType(plan, nextStep, journalPath, skipPermissions);
					break;

				case "V":
					if (!nextStep.isAllowManualValidation()) {
						LOGGER.error("Manual validation is not available for this step.");
						return false;
					}
					// Verify step - if validation fails, exit immediately
					stepCompleted = checkStepValidation(nextStep);
					if (!stepCompleted) {
						return true; // Exit without showing another prompt
					}
					break;

				case "M":
					// Mark complete
				stepCompleted = true;
				break;

				case "X":
					// Exit
					LOGGER.info("Exiting. Run 'smc-upgrader --ai:continue' to return to this step.");
					return false;

				default:
					LOGGER.error("Invalid choice: {}", choice);
					return false;
			}
		} else {
			// Execute directly without menu
			stepCompleted = executeStepByToolType(plan, nextStep, journalPath, skipPermissions);
		}

		// If step didn't auto-complete and commitAllChanges is true, ask the user
		if (!stepCompleted && nextStep.isCommitAllChangesOnCompletion()) {
			LOGGER.info("");
			stepCompleted = promptForStepCompletion(nextStep);
		}

		// Save updated plan if step was marked complete
		if (stepCompleted) {
			// Commit all changes
			if (nextStep.isCommitAllChangesOnCompletion()) {
				commitAllChanges(nextStep.getTitle());
			}

			nextStep.setStatus(StatusEnum.COMPLETE);
			savePlan(planFile, plan, nextStep, true);
			LOGGER.info("");
			LOGGER.info("Step marked as complete.");
		}

		// Exit after action
		LOGGER.info("");
		LOGGER.info("Exiting. Please verify the work, then run 'smc-upgrader --ai:continue' to resume or proceed to the next step.");

		return true;
	}

	/**
	 * Set the test choice (for testing only).
	 *
	 * @param choice the choice to use instead of prompting
	 */
	void setTestChoice(final String choice) {
		this.testChoice = choice;
	}

	/**
	 * Display a numbered list of all steps in the plan with completion status.
	 *
	 * @param plan the plan document
	 */
	private void displayStepList(final PlanDocument plan) {
		LOGGER.info("Upgrade Steps:");
		LOGGER.info("");

		List<AiPlanStep> steps = plan.getSteps();
		for (int i = 0; i < steps.size(); i++) {
			AiPlanStep step = steps.get(i);
			String stepNumber = (i + 1) + ". ";
			String title = step.getTitle();

			if (StatusEnum.COMPLETE.equals(step.getStatus())) {
				// Use ANSI strikethrough for completed steps
				LOGGER.info("{}\u001B[9m{}\u001B[0m", stepNumber, title);
			} else {
				LOGGER.info("{}{}", stepNumber, title);
			}
		}

		LOGGER.info("");
		LOGGER.info("Progress: {} of {} steps completed", plan.countCompletedSteps(), plan.getTotalSteps());
		LOGGER.info("");
	}

	/**
	 * Prompt the user for their choice.
	 *
	 * @param step the current step
	 * @return the user's choice (E, V, M, or X)
	 */
	private String promptUserChoice(final AiPlanStep step) {
		// If test choice is set, use it instead of prompting
		if (testChoice != null) {
			String choice = testChoice;
			testChoice = null; // Clear after use
			return choice;
		}

		LOGGER.info("What would you like to do?");
		LOGGER.info("  [E] Execute this step");
		if (step.isAllowManualValidation()) {
			LOGGER.info("  [V] Verify that this step is complete");
		}
		LOGGER.info("  [M] Mark this step as complete");
		LOGGER.info("  [X] Exit");
		LOGGER.info("");

		Console console = System.console();
		String response;

		if (console != null) {
			response = console.readLine("Your choice: ");
		} else {
			// Fallback for environments without console (like IDEs)
			Scanner scanner = new Scanner(System.in);
			System.out.print("Your choice: ");
			response = scanner.nextLine();
		}

		return response != null ? response.trim() : "X";
	}

	/**
	 * Prompt the user to confirm if the step was successfully completed.
	 *
	 * @param step the step to check
	 * @return true if the user confirms completion
	 * @throws IOException if an error occurs
	 */
	private boolean promptForStepCompletion(final AiPlanStep step) throws IOException {
		// If test choice is set, use it instead of prompting
		if (testChoice != null) {
			String choice = testChoice;
			testChoice = null; // Clear after use
			if ("V".equalsIgnoreCase(choice)) {
				return checkStepValidation(step);
			}
			return "Y".equalsIgnoreCase(choice) || "M".equalsIgnoreCase(choice);
		}

		LOGGER.info("Was this step successfully completed?");
		LOGGER.info("  [Y/M] Mark this step as complete");
		if (step.isAllowManualValidation()) {
			LOGGER.info("  [V] Verify that this step is complete");
		}
		LOGGER.info("  [N/X] Exit");
		LOGGER.info("");

		Console console = System.console();
		String response;

		if (console != null) {
			response = console.readLine("Your choice: ");
		} else {
			// Fallback for environments without console (like IDEs)
			Scanner scanner = new Scanner(System.in);
			System.out.print("Your choice: ");
			response = scanner.nextLine();
		}

		if (response != null) {
			String choice = response.trim();
			if (choice.equalsIgnoreCase("V")) {
				if (!step.isAllowManualValidation()) {
					LOGGER.error("Manual validation is not available for this step.");
					return false;
				}
				return checkStepValidation(step);
			}
			return choice.equalsIgnoreCase("Y") || choice.equalsIgnoreCase("M");
		}

		return false;
	}

	/**
	 * Check step validation by running the validation command.
	 *
	 * @param step the step to validate
	 * @return true if validation passed and step should be marked complete
	 * @throws IOException if an error occurs
	 */
	private boolean checkStepValidation(final AiPlanStep step) throws IOException {
		if (!step.hasValidationCommand()) {
			LOGGER.warn("No validation command defined for this step.");
			LOGGER.warn("Use [M] to manually mark complete or [E] to execute the step.");
			return false;
		}

		LOGGER.info("Running validation command: {}", step.getValidationCommand());

		boolean validationPassed = runValidationCommand(step.getValidationCommand());

		LOGGER.info("");
		if (validationPassed) {
			LOGGER.info("Validation passed!");
			return true;
		} else {
			LOGGER.warn("Validation failed. Step remains incomplete.");
			LOGGER.warn("Review the output above and run 'smc-upgrader --ai:continue' to try again.");
			return false;
		}
	}

	/**
	 * Execute a step based on its tool type.
	 *
	 * @param plan            the plan that contains the step
	 * @param step            the step to execute
	 * @param journalPath     the journal file path of the step, relative to the working directory
	 * @param skipPermissions whether to skip permission prompts for the CLI LLM
	 * @return true if the step was completed successfully
	 * @throws IOException if an error occurs
	 */
	private boolean executeStepByToolType(final PlanDocument plan, final AiPlanStep step, final String journalPath,
			final boolean skipPermissions) throws IOException {
		ToolTypeEnum toolType = step.getTool();
		if (toolType == null) {
			LOGGER.error("No tool specified for step: {}", step.getTitle());
			return false;
		}

		switch (toolType) {
			case SMC_UPGRADER:
				return executeSmcUpgraderStep(step, journalPath);
			case LLM:
				return executeLlmStep(plan, step, journalPath, skipPermissions);
			case VALIDATION_ONLY:
				return executeValidationOnlyStep(step);
			case AST_GREP:
				return executeAstGrepStep(step, journalPath);
			default:
				LOGGER.error("Unknown tool: {}", toolType);
				return false;
		}
	}

	/**
	 * Execute an smc-upgrader step.
	 *
	 * @param step        the step to execute
	 * @param journalPath the journal file path of the step, relative to the working directory
	 * @return true if the step should be auto-marked complete
	 * @throws IOException if an error occurs
	 */
	private boolean executeSmcUpgraderStep(final AiPlanStep step, final String journalPath) throws IOException {
		LOGGER.info("Executing smc-upgrader step: {}", step.getTitle());

		// Get target version from step
		String targetVersion = step.getVersion();

		if (targetVersion != null && !targetVersion.trim().isEmpty()) {
			LOGGER.info("Performing upgrade to version: {}", targetVersion);

			try {
				// Execute the upgrade with standard options
				final UpgradeReport report = upgradeController.performUpgrade(
						targetVersion,
						false,  // doCleanWorkingDirectoryCheck
						true,   // doFetch
						false,  // doRevertPatches
						true,  // doMerge
						true,  // doConflictResolution
						true   // doDiffResolution
				);

				LOGGER.info("Upgrade completed successfully.");
				writeMergeJournal(journalPath, step, report, null);

				// Run validation if specified
				if (step.hasValidationCommand()) {
					LOGGER.info("Running validation command: {}", step.getValidationCommand());
					boolean validationPassed = runValidationCommand(step.getValidationCommand());

					if (validationPassed) {
						LOGGER.info("Validation passed.");
						return true;
					} else {
						LOGGER.warn("Validation failed. Step not marked as complete.");
						LOGGER.warn("Please resolve the issue and run 'smc-upgrader --ai:continue' again.");
						return false;
					}
				} else {
					// No validation command - auto-complete after successful upgrade
					return true;
				}
			} catch (RuntimeException e) {
				LOGGER.error("Upgrade failed", e);
				writeMergeJournal(journalPath, step, null, e.getMessage() == null ? e.getClass().getName() : e.getMessage());
				LOGGER.warn("Step not marked as complete.");
				LOGGER.warn("Please resolve the issue and run 'smc-upgrader --ai:continue' again.");
				return false;
			}
		} else {
			LOGGER.warn("No version specified for this step.");
			LOGGER.warn("Step cannot be executed automatically.");

			// Run validation if specified
			if (step.hasValidationCommand()) {
				LOGGER.info("Running validation command: {}", step.getValidationCommand());
				boolean validationPassed = runValidationCommand(step.getValidationCommand());

				if (validationPassed) {
					LOGGER.info("Validation passed.");
					return true;
				} else {
					LOGGER.warn("Validation failed. Step not marked as complete.");
					LOGGER.warn("Please resolve the issue and run 'smc-upgrader --ai:continue' again.");
					return false;
				}
			} else {
				// No validation command and can't execute - don't auto-complete
				LOGGER.warn("Please complete this step manually and mark it as complete in the plan file.");
				return false;
			}
		}
	}

	private void writeMergeJournal(final String journalPath, final AiPlanStep step, final UpgradeReport report,
			final String failureMessage) {
		try {
			createMergeJournalWriter().write(journalPath, step.getTitle(), report, failureMessage);
		} catch (IOException e) {
			LOGGER.warn("Could not write the merge step to {}: {}", journalPath, e.getMessage());
		}
	}

	/**
	 * Create the writer for the Git merge step journal.
	 *
	 * @return the writer
	 */
	protected MergeJournalWriter createMergeJournalWriter() {
		return new MergeJournalWriter(workingDir, Clock.systemDefaultZone());
	}

	/**
	 * Execute a validation-only step. This simply runs the validation command without invoking the CLI LLM.
	 *
	 * @param step the step to execute
	 * @return true if validation passes, false otherwise
	 * @throws IOException if an error occurs
	 */
	private boolean executeValidationOnlyStep(final AiPlanStep step) throws IOException {
		LOGGER.info("Executing validation-only step: {}", step.getTitle());

		if (!step.hasValidationCommand()) {
			LOGGER.error("Validation-only step requires a validation command.");
			return false;
		}

		LOGGER.info("Running validation command: {}", step.getValidationCommand());
		boolean validationPassed = runValidationCommand(step.getValidationCommand());

		if (validationPassed) {
			LOGGER.info("Validation passed.");
			return true;
		} else {
			LOGGER.warn("Validation failed. Step not marked as complete.");
			LOGGER.warn("Please resolve the issue and run 'smc-upgrader --ai:continue' again.");
			return false;
		}
	}

	/**
	 * Execute an ast-grep recipe step. Delegates to {@link AstGrepExecutor}.
	 *
	 * @param step        the step to execute
	 * @param journalPath the journal file path of the step, relative to the working directory
	 * @return true if recipes ran successfully (or no recipes found), false on failure
	 * @throws IOException if an error occurs
	 */
	private boolean executeAstGrepStep(final AiPlanStep step, final String journalPath) throws IOException {
		String version = step.getVersion();
		if (version == null || version.trim().isEmpty()) {
			LOGGER.warn("No version specified for ast-grep step.");
			return false;
		}

		final RecipeReport report;
		try {
			report = createAstGrepExecutor().run(version);
		} catch (IOException e) {
			writeRecipeJournal(journalPath, step, new RecipeReport(version),
					e.getMessage() == null ? e.getClass().getName() : e.getMessage());
			throw e;
		}
		writeRecipeJournal(journalPath, step, report, null);
		return report.isSuccess();
	}

	private void writeRecipeJournal(final String journalPath, final AiPlanStep step, final RecipeReport report,
			final String failureMessage) {
		try {
			createRecipeJournalWriter().write(journalPath, step.getTitle(), report, failureMessage);
		} catch (IOException e) {
			LOGGER.warn("Could not write the recipe step to {}: {}", journalPath, e.getMessage());
		}
	}

	/**
	 * Create the writer for the ast-grep recipe step journal.
	 *
	 * @return the writer
	 */
	protected RecipeJournalWriter createRecipeJournalWriter() {
		return new RecipeJournalWriter(workingDir, Clock.systemDefaultZone());
	}

	/**
	 * Create an AstGrepExecutor instance. Overridable for testing.
	 *
	 * @return the AstGrepExecutor
	 */
	protected AstGrepExecutor createAstGrepExecutor() {
		try {
			AiAssistConfigModel config = AiAssistConfigModel.loadFromResource();
			return new AstGrepExecutor(workingDir, config.getVersions(), gitClient);
		} catch (IOException e) {
			LOGGER.warn("Could not load config for version ordering. Using empty version list.");
			return new AstGrepExecutor(workingDir, new ArrayList<>(), gitClient);
		}
	}

	/**
	 * Execute an LLM step.
	 *
	 * @param plan the plan that contains the step
	 * @param step the step to execute
	 * @param journalPath the journal file path of the step, relative to the working directory
	 * @param skipPermissions indicates if the CLI LLM should be executed with the skip permissions parameter
	 * @return false (LLM steps are never auto-completed, even on success)
	 * @throws IOException if an error occurs
	 */
	private boolean executeLlmStep(final PlanDocument plan, final AiPlanStep step, final String journalPath,
			final boolean skipPermissions) throws IOException {
		LOGGER.info("This step requires assistance from the configured CLI LLM.");
		LOGGER.info("");

		// Invoke the LLM with the prompt
		if (step.getPrompt() != null && !step.getPrompt().trim().isEmpty()) {
			// Build the full prompt including validation command if present
			String fullPrompt = step.getPrompt();
			if (step.hasValidationCommand()) {
				fullPrompt += "\n\nValidation command: " + step.getValidationCommand();
			}
			fullPrompt += "\n\n" + buildScopeInstruction(plan, step);
			fullPrompt += "\n\n" + buildJournalInstruction(journalPath, step.getTitle());

			CliLlmInvoker llmInvoker = createCliLlmInvoker(skipPermissions);
			boolean llmSuccess = llmInvoker.invoke(fullPrompt);

			LOGGER.info("");
			if (llmSuccess) {
				LOGGER.info("The CLI LLM completed successfully.");
			} else {
				LOGGER.warn("The CLI LLM did not complete successfully.");
			}
		} else {
			LOGGER.warn("No prompt defined for this LLM step.");
			LOGGER.info("Please manually complete: {}", step.getTitle());
		}

		return false;
	}

	/**
	 * Build the instruction that limits the LLM to the current step and names the work of the later steps in the same
	 * version transition.
	 *
	 * @param plan the plan that contains the step
	 * @param step the step to execute
	 * @return the scope instruction
	 */
	String buildScopeInstruction(final PlanDocument plan, final AiPlanStep step) {
		String instruction = String.format(SCOPE_INSTRUCTION_FORMAT, step.getTitle());
		List<AiPlanStep> laterSteps = plan.findLaterStepsInTransition(step);
		if (!laterSteps.isEmpty()) {
			instruction += String.format(LATER_STEPS_FORMAT, laterSteps.stream()
					.map(laterStep -> "\"" + laterStep.getTitle() + "\"")
					.collect(Collectors.joining("; ")));
		}
		return instruction;
	}

	/**
	 * Build the instruction that tells the LLM to record its reasoning for a step in the step's journal file.
	 *
	 * @param journalPath the journal file path of the step, relative to the working directory
	 * @param stepTitle   the title of the step, used as the journal file heading
	 * @return the journal instruction
	 */
	String buildJournalInstruction(final String journalPath, final String stepTitle) {
		return String.format(JOURNAL_INSTRUCTION_FORMAT, journalPath, stepTitle);
	}

	/**
	 * Create a CliLlmInvoker with the appropriate settings.
	 *
	 * @param skipPermissions whether to skip permission prompts
	 * @return the CliLlmInvoker
	 */
	protected CliLlmInvoker createCliLlmInvoker(final boolean skipPermissions) {
		return new CliLlmInvoker(workingDir, skipPermissions, llmConfig);
	}

	/**
	 * Run a validation command, streaming its output directly to the terminal.
	 *
	 * @param command the command to run
	 * @return true if the command exited with code 0
	 * @throws IOException if an error occurs
	 */
	boolean runValidationCommand(final String command) throws IOException {
		try {
			int exitCode = shellCommand.run(command, processBuilder -> processBuilder
					.directory(workingDir)
					.inheritIO());
			return exitCode == 0;
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new IOException("Validation command interrupted", e);
		}
	}

	/**
	 * Save the plan back to the file.
	 *
	 * @param planFile      the plan file
	 * @param plan          the plan document
	 * @param step          the step being updated
	 * @param shouldCommit  whether to commit the plan file
	 * @throws IOException if an error occurs
	 */
	private void savePlan(final File planFile, final PlanDocument plan, final AiPlanStep step, final boolean shouldCommit)
			throws IOException {
		String markdown = MarkdownWriter.generateMarkdown(
				plan.getSteps(), plan.getFromVersion(), plan.getToVersion(), plan.isSkipPermissions());
		Files.write(planFile.toPath(), markdown.getBytes(StandardCharsets.UTF_8));

		// Commit to git if configured to do so and shouldCommit is true
		if (shouldCommit && step.isCommitPlanOnCompletion()) {
			commitPlanFile("Mark step as " + step.getStatus().getValue() + ": " + step.getTitle());
		}
	}

	/**
	 * Save the plan to a file and commit with a custom message.
	 *
	 * @param planFile      the plan file
	 * @param plan          the plan document
	 * @param commitMessage the commit message
	 * @throws IOException if an error occurs
	 */
	private void savePlan(final File planFile, final PlanDocument plan, final String commitMessage) throws IOException {
		String markdown = MarkdownWriter.generateMarkdown(
				plan.getSteps(), plan.getFromVersion(), plan.getToVersion(), plan.isSkipPermissions());
		Files.write(planFile.toPath(), markdown.getBytes(StandardCharsets.UTF_8));

		// Always commit with the provided message
		commitPlanFile(commitMessage);
	}

	/**
	 * Create a GitClient for the working directory.
	 *
	 * @param workingDir the working directory
	 * @return a GitClient, or null if not in a git repository
	 */
	private GitClient createGitClient(final File workingDir) {
		try {
			FileRepositoryBuilder builder = new FileRepositoryBuilder();
			Repository repository = builder
					.setWorkTree(workingDir)
					.readEnvironment()
					.findGitDir()
					.build();
			return new GitClientImpl(repository);
		} catch (IOException e) {
			// Not in a git repository
			LOGGER.debug("Could not create GitClient: {}", e.getMessage());
			return null;
		}
	}

	/**
	 * Commit the plan file to git.
	 *
	 * @param message the commit message
	 */
	private void commitPlanFile(final String message) {
		LOGGER.info("Committing plan file...");

		// Stage the plan file
		gitClient.stage(Constants.PLAN_FILE_NAME);

		// Commit the plan file
		gitClient.commit(message);

		LOGGER.info("Committed plan file: {}", message);
	}

	/**
	 * Commit all changes in the working directory.
	 *
	 * @param message the commit message
	 */
	private void commitAllChanges(final String message) {
		LOGGER.info("Committing source changes...");

		// Stage all changes (modified, new, and deleted files)
		gitClient.stageAll();

		// Unstage the plan file - it should be committed separately.
		// The step's journal file in Constants.JOURNAL_DIR_NAME stays staged on purpose, so it is committed with the step changes.
		gitClient.unstage(Constants.PLAN_FILE_NAME);

		// Commit all changes
		gitClient.commit(message);

		LOGGER.info("Committed source changes: {}", message);
	}
}
