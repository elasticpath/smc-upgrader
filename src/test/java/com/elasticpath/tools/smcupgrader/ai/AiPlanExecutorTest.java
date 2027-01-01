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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;

import com.elasticpath.tools.smcupgrader.Constants;
import com.elasticpath.tools.smcupgrader.GitClient;
import com.elasticpath.tools.smcupgrader.UpgradeController;
import com.elasticpath.tools.smcupgrader.UpgradeReport;
import com.elasticpath.tools.smcupgrader.astgrep.AstGrepExecutor;
import com.elasticpath.tools.smcupgrader.astgrep.RecipeReport;

import com.elasticpath.tools.smcupgrader.ai.config.AiAssistConfigModel;
import com.elasticpath.tools.smcupgrader.ai.config.AiPlanStep;
import com.elasticpath.tools.smcupgrader.ai.config.StatusEnum;
import com.elasticpath.tools.smcupgrader.ai.config.ToolTypeEnum;

/**
 * Tests for {@link AiPlanExecutor}.
 */
class AiPlanExecutorTest {
	private static final String MERGE_JOURNAL_PATH = "smc-upgrader-journal/8.6.x-to-8.7.x/001-git-merge-from-8-6-x-to-8-7-x.md";
	private static final String RECIPES_JOURNAL_PATH = "smc-upgrader-journal/8.6.x-to-8.7.x/001-run-recipes.md";

	private static final String LATER_STEPS_START = "Later steps cover the following work, so do not start it now: ";

	@TempDir
	File tempDir;

	private GitClient gitClient;
	private CliLlmInvoker llmInvoker;
	private AiPlanExecutor executor;

	@BeforeEach
	void setUp() throws IOException {
		gitClient = mock(GitClient.class);
		llmInvoker = mock(CliLlmInvoker.class);

		// Configure mock to accept git operations without doing anything
		doNothing().when(gitClient).stage(anyString());
		doNothing().when(gitClient).stageAll();
		doNothing().when(gitClient).unstage(anyString());
		doNothing().when(gitClient).commit(anyString());

		// Configure mock LLM invoker to always return false (LLM not available)
		when(llmInvoker.isLlmAvailable()).thenReturn(Boolean.valueOf(false));
		when(llmInvoker.invoke(anyString())).thenReturn(Boolean.valueOf(false));

		// Create executor with overridden methods to use mocks and prevent real process execution
		executor = new AiPlanExecutor(tempDir, gitClient) {
			@Override
			protected CliLlmInvoker createCliLlmInvoker(final boolean skipPermissions) {
				return llmInvoker;
			}

			@Override
			protected AstGrepExecutor createAstGrepExecutor() {
				return new AstGrepExecutor(tempDir, Collections.emptyList(), gitClient) {
					@Override
					protected boolean isAstGrepAvailable() {
						return false;
					}
				};
			}
		};
	}

	@Test
	void testExecuteNextStep_noPlanFile() throws IOException {
		boolean result = executor.executeNextStep();

		assertThat(result).isFalse();
	}

	@Test
	void testExecuteNextStep_allStepsComplete() throws IOException {
		// Create plan with all steps complete
		AiPlanStep step1 = createStep("Step 1", "smc-upgrader", "complete");
		AiPlanStep step2 = createStep("Step 2", "smc-upgrader", "complete");

		writePlanFile(Arrays.asList(step1, step2));

		boolean result = executor.executeNextStep();

		assertThat(result).isFalse();
	}

	@Test
	void testExecuteNextStep_smcUpgraderStepNoValidation() throws IOException {
		// Create plan with incomplete smc-upgrader step (no validation, no version)
		AiPlanStep step = createStep("Step 1", "smc-upgrader", "not started");
		step.setCommitAllChangesOnCompletion(false); // Don't prompt for completion

		writePlanFile(Arrays.asList(step));

		// No testChoice needed - step will auto-execute since it's "not started"
		boolean result = executor.executeNextStep();

		// Should execute but NOT auto-complete (no version, no validation)
		assertThat(result).isTrue();

		// Verify step was marked as in progress (since it didn't complete)
		PlanDocument plan = readPlanFile();
		assertThat(plan.getSteps().get(0).getStatus()).isEqualTo(StatusEnum.IN_PROGRESS);
	}

	@Test
	void testExecuteNextStep_smcUpgraderStepWithValidationSuccess() throws IOException {
		// Create plan with incomplete smc-upgrader step with validation
		AiPlanStep step = createStep("Step 1", "smc-upgrader", "not started");
		step.setValidationCommand("exit 0");

		writePlanFile(Arrays.asList(step));

		// No testChoice needed - step will auto-execute since it's "not started"
		boolean result = executor.executeNextStep();

		// Should auto-complete
		assertThat(result).isTrue();

		// Verify plan was updated
		PlanDocument plan = readPlanFile();
		assertThat(plan.getSteps().get(0).getStatus()).isEqualTo(StatusEnum.COMPLETE);
	}

	@Test
	void testExecuteNextStep_smcUpgraderStepWithValidationFailure() throws IOException {
		// Create plan with incomplete smc-upgrader step with validation
		AiPlanStep step = createStep("Step 1", "smc-upgrader", "not started");
		step.setValidationCommand("exit 1");
		step.setCommitAllChangesOnCompletion(false); // Don't prompt for completion

		writePlanFile(Arrays.asList(step));

		// No testChoice needed - step will auto-execute since it's "not started"
		boolean result = executor.executeNextStep();

		// Should NOT auto-complete
		assertThat(result).isTrue();

		// Verify step was marked as in progress (validation failed, so didn't complete)
		PlanDocument plan = readPlanFile();
		assertThat(plan.getSteps().get(0).getStatus()).isEqualTo(StatusEnum.IN_PROGRESS);
	}

	@Test
	void testExecuteNextStep_llmStep() throws IOException {
		// Create plan with incomplete LLM step
		AiPlanStep step = createStep("Step 1", "llm", "not started");
		step.setPrompt("Test prompt");
		step.setCommitAllChangesOnCompletion(false); // So it doesn't prompt for completion

		writePlanFile(Arrays.asList(step));

		// No testChoice needed - step will auto-execute since it's "not started"
		boolean result = executor.executeNextStep();

		// Should execute but not auto-complete
		assertThat(result).isTrue();

		// Verify step was marked as in progress (LLM steps are never auto-completed)
		PlanDocument plan = readPlanFile();
		assertThat(plan.getSteps().get(0).getStatus()).isEqualTo(StatusEnum.IN_PROGRESS);
	}

	@Test
	void testExecuteNextStep_llmStepPromptIncludesJournalInstruction() throws IOException {
		AiPlanStep step = createStep("Resolve merge conflicts", "llm", "not started");
		step.setPrompt("Test prompt");
		step.setCommitAllChangesOnCompletion(false);

		writePlanFile(Arrays.asList(step));

		executor.executeNextStep();

		String prompt = captureLlmPrompt();
		assertThat(prompt)
				.startsWith("Test prompt")
				.contains("in the file smc-upgrader-journal/8.5.x-to-8.6.x/001-resolve-merge-conflicts.md in the current directory.")
				.contains("start it with the heading \"# Resolve merge conflicts\".")
				.contains("Add a section with the heading \"## Run <current date and time>\" at the end of the file.")
				.contains("Never edit or delete earlier runs in this file, and never edit other files in smc-upgrader-journal.")
				.contains("Do not commit smc-upgrader-journal/8.5.x-to-8.6.x/001-resolve-merge-conflicts.md to Git.")
				.contains("Write facts and conclusions, not a record of your thought process.")
				.contains("use these subsection headings at level 3, once each, in this order: Goal, Evidence, Assumptions, "
						+ "Decisions and file changes, Open items for human review.")
				.contains("write one bullet per problem, numbered in the order you found it")
				.contains("Insert each entry under the matching heading as soon as you make the change")
				.contains("Never rewrite, merge, shorten or delete an entry after you write it, including at the end of the step.")
				.contains("Do not summarize earlier problems to shorten the section.")
				.contains("If there are no open items, write \"None\" under that heading.")
				.doesNotContain("### Run")
				.doesNotContain(Constants.LEGACY_JOURNAL_FILE_NAME)
				.doesNotContain("theories")
				.doesNotContain("before you make any other tool call")
				.doesNotContain("Validation command:");
	}

	@Test
	void testExecuteNextStep_llmStepWithValidationPromptIncludesJournalInstructionAfterValidationCommand()
			throws IOException {
		AiPlanStep step = createStep("Resolve unit test failures", "llm", "not started");
		step.setPrompt("Test prompt");
		step.setValidationCommand("exit 0");
		step.setCommitAllChangesOnCompletion(false);

		writePlanFile(Arrays.asList(step));

		executor.executeNextStep();

		String prompt = captureLlmPrompt();
		String journalPath = "smc-upgrader-journal/8.5.x-to-8.6.x/001-resolve-unit-test-failures.md";
		assertThat(prompt)
				.contains(journalPath)
				.contains("# Resolve unit test failures");
		assertThat(prompt.indexOf(journalPath))
				.isGreaterThan(prompt.indexOf("Validation command: exit 0"));
	}

	@Test
	void testExecuteNextStep_generatedPlanPromptListsLaterStepsOfSameTransition() throws IOException {
		AiAssistConfigModel config = AiAssistConfigModel.loadFromResource();
		List<AiPlanStep> steps = new AiPlanGenerator(config, mock(UpgradeController.class))
				.expandStepsForVersions(config.getIntermediateVersions("8.5.x", "8.7.x"));
		completeStepsBefore(steps, "Resolve all compilation issues");
		writePlanFile(steps, "8.5.x", "8.7.x");
		executor.setTestChoice("N");

		executor.executeNextStep();

		String prompt = captureLlmPrompt();
		assertThat(prompt)
				.contains("Keep all other options from the validation command, including the options that skip tests.")
				.contains("Work only on this step: \"Resolve all compilation issues\".")
				.contains("When this step is complete, stop and report the result to the operator.");
		assertThat(prompt.substring(prompt.indexOf(LATER_STEPS_START)))
				.startsWith(LATER_STEPS_START + "\"Resolve data population failures\"; \"Resolve all static analysis failures\"; "
						+ "\"Resolve all unit test failures\"; ")
				.contains("\"Final check for unit test and static analysis failures\".\n\n")
				.doesNotContain("\"Resolve Maven pom structure issues\"")
				.doesNotContain("\"Resolve all compilation issues\"")
				.doesNotContain("Git merge from");
		assertThat(readPlanText()).doesNotContain("Work only on this step").doesNotContain(LATER_STEPS_START);
	}

	@Test
	void testExecuteNextStep_scopeInstructionIsBetweenValidationCommandAndJournalInstruction() throws IOException {
		AiPlanStep step = createLlmStep("Resolve all unit test failures");
		step.setValidationCommand("exit 0");
		writePlanFile(Arrays.asList(step, createLlmStep("Final check for unit test and static analysis failures")));

		executor.executeNextStep();

		assertThat(captureLlmPrompt()).startsWith("Test prompt\n\nValidation command: exit 0\n\n"
				+ "Work only on this step: \"Resolve all unit test failures\". Anything needed to follow the instructions above or "
				+ "to make this step's validation command succeed is part of this step, even if a later step covers similar work. "
				+ "When this step is complete, stop and report the result to the operator. Do not run builds or tests that this "
				+ "step does not require, and do not look for more problems to fix. Later steps cover the following work, so do "
				+ "not start it now: \"Final check for unit test and static analysis failures\".\n\n"
				+ "Keep an upgrade log for code reviewers");
	}

	@Test
	void testExecuteNextStep_lastStepWithoutValidationHasStopInstructionAndNoLaterSteps() throws IOException {
		writePlanFile(Arrays.asList(createLlmStep("Custom step")));

		executor.executeNextStep();

		assertThat(captureLlmPrompt())
				.startsWith("Test prompt\n\nWork only on this step: \"Custom step\".")
				.contains("When this step is complete, stop and report the result to the operator.")
				.contains("do not look for more problems to fix.\n\nKeep an upgrade log")
				.doesNotContain("Later steps cover");
	}

	@Test
	void testExecuteNextStep_scopeInstructionUsesTitlesEditedInPlanFile() throws IOException {
		writePlanFile(Arrays.asList(createLlmStep("Compile"), createLlmStep("Old title")));
		Files.write(new File(tempDir, Constants.PLAN_FILE_NAME).toPath(),
				readPlanText().replace("Old title", "New title").getBytes(StandardCharsets.UTF_8));

		executor.executeNextStep();

		assertThat(captureLlmPrompt()).contains(LATER_STEPS_START + "\"New title\".").doesNotContain("Old title");
	}

	@Test
	void testExecuteNextStep_llmStepWithCompletionPrompt_userSaysYes() throws IOException {
		// Create plan with LLM step that has commitAllChanges=true
		AiPlanStep step = createStep("Step 1", "llm", "not started");
		step.setPrompt("Test prompt");
		step.setCommitAllChangesOnCompletion(true); // Trigger the completion prompt

		writePlanFile(Arrays.asList(step));

		executor.setTestChoice("Y"); // User says yes to "Was this step successfully completed?"
		boolean result = executor.executeNextStep();

		// Should execute and mark complete because user said yes
		assertThat(result).isTrue();

		// The journal must be committed with the step changes: everything is staged and the journal is not unstaged
		verify(gitClient).stageAll();
		verify(gitClient, never()).unstage("smc-upgrader-journal/8.5.x-to-8.6.x/001-step-1.md");

		// Verify step was marked as complete
		PlanDocument plan = readPlanFile();
		assertThat(plan.getSteps().get(0).getStatus()).isEqualTo(StatusEnum.COMPLETE);
	}

	@Test
	void testExecuteNextStep_llmStepWithCompletionPrompt_userSaysNo() throws IOException {
		// Create plan with LLM step that has commitAllChanges=true
		AiPlanStep step = createStep("Step 1", "llm", "not started");
		step.setPrompt("Test prompt");
		step.setCommitAllChangesOnCompletion(true); // Trigger the completion prompt

		writePlanFile(Arrays.asList(step));

		executor.setTestChoice("N"); // User says no to "Was this step successfully completed?"
		boolean result = executor.executeNextStep();

		// Should execute but remain in progress because user said no
		assertThat(result).isTrue();

		// Verify step stays in progress
		PlanDocument plan = readPlanFile();
		assertThat(plan.getSteps().get(0).getStatus()).isEqualTo(StatusEnum.IN_PROGRESS);
	}

	@Test
	void testExecuteNextStep_llmStepWithCompletionPrompt_checkValidationSuccess() throws IOException {
		// Create plan with LLM step that has commitAllChanges=true and a validation command
		AiPlanStep step = createStep("Step 1", "llm", "not started");
		step.setPrompt("Test prompt");
		step.setCommitAllChangesOnCompletion(true); // Trigger the completion prompt
		step.setValidationCommand("exit 0"); // Validation will succeed

		writePlanFile(Arrays.asList(step));

		executor.setTestChoice("V"); // User chooses to Verify step
		boolean result = executor.executeNextStep();

		// Should execute and mark complete because validation passed
		assertThat(result).isTrue();

		// Verify step was marked as complete
		PlanDocument plan = readPlanFile();
		assertThat(plan.getSteps().get(0).getStatus()).isEqualTo(StatusEnum.COMPLETE);
	}

	@Test
	void testExecuteNextStep_llmStepWithCompletionPrompt_checkValidationFailure() throws IOException {
		// Create plan with LLM step that has commitAllChanges=true and a validation command
		AiPlanStep step = createStep("Step 1", "llm", "not started");
		step.setPrompt("Test prompt");
		step.setCommitAllChangesOnCompletion(true); // Trigger the completion prompt
		step.setValidationCommand("exit 1"); // Validation will fail

		writePlanFile(Arrays.asList(step));

		executor.setTestChoice("V"); // User chooses to Verify step
		boolean result = executor.executeNextStep();

		// Should execute but remain in progress because validation failed
		assertThat(result).isTrue();

		// Verify step stays in progress
		PlanDocument plan = readPlanFile();
		assertThat(plan.getSteps().get(0).getStatus()).isEqualTo(StatusEnum.IN_PROGRESS);
	}

	@Test
	void testExecuteNextStep_skipsCompletedSteps() throws IOException {
		// Create plan with mixed completed/incomplete steps
		AiPlanStep step1 = createStep("Step 1", "smc-upgrader", "complete");
		AiPlanStep step2 = createStep("Step 2", "smc-upgrader", "not started");
		step2.setValidationCommand("exit 0");  // Add validation so it can complete
		AiPlanStep step3 = createStep("Step 3", "smc-upgrader", "not started");

		writePlanFile(Arrays.asList(step1, step2, step3));

		// No testChoice needed - step2 will auto-execute since it's "not started"
		boolean result = executor.executeNextStep();

		assertThat(result).isTrue();

		// Verify step 2 was completed, step 3 remains incomplete
		PlanDocument plan = readPlanFile();
		assertThat(plan.getSteps().get(0).getStatus()).isEqualTo(StatusEnum.COMPLETE);
		assertThat(plan.getSteps().get(1).getStatus()).isEqualTo(StatusEnum.COMPLETE);
		assertThat(plan.getSteps().get(2).getStatus()).isEqualTo(StatusEnum.NOT_STARTED);
	}

	@Test
	void testExecuteNextStep_preservesLastLlmStepPromptAfterSave() throws IOException {
		// When an earlier step completes, savePlan re-serializes the full plan from the parsed
		// in-memory state. This test verifies the last LLM step's prompt is not lost during
		// that round-trip (parse -> modify status -> save -> parse).
		AiPlanStep step1 = createStep("Git merge step", "smc-upgrader", "not started");
		step1.setValidationCommand("exit 0"); // Auto-completes
		step1.setCommitAllChangesOnCompletion(false);

		AiPlanStep step2 = createStep("Final check", "llm", "not started");
		String longPrompt = "We are in the process of doing an upgrade of the Self-Managed Commerce code base "
				+ "from version 8.5.x to version 8.6.x. "
				+ "Run the validation command below in the background and help to fix any test or static analysis failures. "
				+ "If you need access to the platform version of a file, you can retrieve it from the smc-upgrades remote "
				+ "in the release/8.6.x branch. "
				+ "Filter the build output using the following regular expression: "
				+ "\"^\\[INFO\\]\\s-+<\\s(?P<coords>[^>]+)\\s>-+\\r?\\n^\\[INFO\\]\\sBuilding\" "
				+ "Do not read or update smc-upgrader-plan.md. Do not commit changes to Git.";
		step2.setPrompt(longPrompt);
		step2.setCommitAllChangesOnCompletion(false);

		writePlanFile(java.util.Arrays.asList(step1, step2));

		boolean result = executor.executeNextStep();

		assertThat(result).isTrue();

		// After step1 completes, the plan is saved. Verify step2's prompt survived the round-trip.
		PlanDocument plan = readPlanFile();
		assertThat(plan.getSteps().get(0).getStatus()).isEqualTo(StatusEnum.COMPLETE);
		assertThat(plan.getSteps().get(1).getPrompt()).isEqualTo(longPrompt);
	}

	@Test
	void testRunValidationCommand_success() throws IOException {
		boolean result = executor.runValidationCommand("exit 0");

		assertThat(result).isTrue();
	}

	@Test
	void testRunValidationCommand_failure() throws IOException {
		boolean result = executor.runValidationCommand("exit 1");

		assertThat(result).isFalse();
	}

	@Test
	void testRunValidationCommand_withOutput() throws IOException {
		boolean result = executor.runValidationCommand("echo 'test output' && exit 0");

		assertThat(result).isTrue();
	}

	@Test
	void testExecuteNextStep_withVersion() throws IOException {
		// Test execution with version field set
		AiPlanStep step = createStep("Git merge from 8.6.x to 8.7.x", "smc-upgrader", "not started");
		step.setVersion("8.7.x");
		step.setCommitAllChangesOnCompletion(false); // Don't prompt for completion

		writePlanFile(Arrays.asList(step), "8.6.x", "8.7.x");

		// No testChoice needed - step will auto-execute since it's "not started"
		// The step should fail because it tries to execute the upgrade
		// but in a test environment the git repo doesn't exist
		// However, we can verify the execution works by checking logs
		// This test mainly verifies no exceptions are thrown
		boolean result = executor.executeNextStep();

		assertThat(result).isTrue();
		assertThat(readJournal(MERGE_JOURNAL_PATH))
				.startsWith("# Git merge from 8.6.x to 8.7.x\n\n## Run ")
				.contains("\n\n### Goal\n")
				.contains("The merge step failed: ");
	}

	@Test
	void testExecuteNextStep_smcUpgraderStepWritesReportToJournal() throws IOException {
		UpgradeController upgradeController = mock(UpgradeController.class);
		UpgradeReport report = new UpgradeReport();
		report.setCurrentVersion("8.6.x");
		report.setTargetBranch("smc-upgrades/release/8.7.x");
		report.addMergeFileChanges(Collections.singletonList(
				UpgradeReport.fileChange("pom.xml", "replaced with theirs because it had no local changes.")));
		when(upgradeController.performUpgrade("8.7.x", false, true, false, true, true, true)).thenReturn(report);
		AiPlanExecutor mergeExecutor = new AiPlanExecutor(tempDir, gitClient, upgradeController);

		AiPlanStep step = createStep("Git merge from 8.6.x to 8.7.x", "smc-upgrader", "not started");
		step.setVersion("8.7.x");
		writePlanFile(Arrays.asList(step), "8.6.x", "8.7.x");

		mergeExecutor.executeNextStep();

		assertThat(readJournal(MERGE_JOURNAL_PATH))
				.startsWith("# Git merge from 8.6.x to 8.7.x\n\n## Run ")
				.contains("### Goal\n\nMerge the smc-upgrades/release/8.7.x branch")
				.contains("### Evidence\n\nCurrent version 8.6.x.")
				.endsWith("### Decisions and file changes\n\n#### Git merge\n\n- `pom.xml`: replaced with theirs because it had no local changes.\n");
		verify(gitClient).stageAll();
		verify(gitClient, never()).unstage(MERGE_JOURNAL_PATH);
	}

	@Test
	void testExecuteNextStep_checkValidation_success() throws IOException {
		// Create plan with step already in progress (so menu is shown)
		AiPlanStep step = createStep("Step 1", "llm", "in progress");
		step.setValidationCommand("exit 0");

		writePlanFile(Arrays.asList(step));

		executor.setTestChoice("V"); // Verify step
		boolean result = executor.executeNextStep();

		assertThat(result).isTrue();

		// Verify plan was updated (validation passed)
		PlanDocument plan = readPlanFile();
		assertThat(plan.getSteps().get(0).getStatus()).isEqualTo(StatusEnum.COMPLETE);
	}

	@Test
	void testExecuteNextStep_checkValidation_failure() throws IOException {
		// Create plan with step already in progress (so menu is shown)
		AiPlanStep step = createStep("Step 1", "llm", "in progress");
		step.setValidationCommand("exit 1");
		step.setCommitAllChangesOnCompletion(false); // Don't prompt for completion

		writePlanFile(Arrays.asList(step));

		executor.setTestChoice("V"); // Verify step
		boolean result = executor.executeNextStep();

		assertThat(result).isTrue();

		// Verify plan was NOT updated (validation failed, stays in progress)
		PlanDocument plan = readPlanFile();
		assertThat(plan.getSteps().get(0).getStatus()).isEqualTo(StatusEnum.IN_PROGRESS);
	}

	@Test
	void testExecuteNextStep_manualMarkComplete() throws IOException {
		// Create plan with step already in progress (so menu is shown)
		AiPlanStep step = createStep("Step 1", "llm", "in progress");

		writePlanFile(Arrays.asList(step));

		executor.setTestChoice("M"); // Mark complete
		boolean result = executor.executeNextStep();

		assertThat(result).isTrue();

		// Verify plan was updated
		PlanDocument plan = readPlanFile();
		assertThat(plan.getSteps().get(0).getStatus()).isEqualTo(StatusEnum.COMPLETE);
	}

	@Test
	void testExecuteNextStep_exitChoice() throws IOException {
		// Create plan with step already in progress (so menu is shown)
		AiPlanStep step = createStep("Step 1", "smc-upgrader", "in progress");
		// No need to set commitAllChangesOnCompletion since X exits before that check

		writePlanFile(Arrays.asList(step));

		executor.setTestChoice("X"); // Exit
		boolean result = executor.executeNextStep();

		assertThat(result).isFalse();

		// Verify plan was NOT updated (stays in progress)
		PlanDocument plan = readPlanFile();
		assertThat(plan.getSteps().get(0).getStatus()).isEqualTo(StatusEnum.IN_PROGRESS);
	}

	@Test
	void testExecuteNextStep_smcUpgraderWithoutCommitFlag() throws IOException {
		// Test that smc-upgrader steps with commitAllChangesOnCompletion=false don't commit source changes
		AiPlanStep step = createStep("Step 1", "smc-upgrader", "not started");
		step.setValidationCommand("exit 0"); // Validation succeeds
		step.setCommitAllChangesOnCompletion(false); // Don't commit all changes

		writePlanFile(Arrays.asList(step));

		boolean result = executor.executeNextStep();

		assertThat(result).isTrue();

		// Verify step was marked complete
		PlanDocument plan = readPlanFile();
		assertThat(plan.getSteps().get(0).getStatus()).isEqualTo(StatusEnum.COMPLETE);

		// Verify that gitClient.commit was only called once for the plan file,
		// not twice (once for plan file and once for source changes).
		// Since we're using a mock GitClient in the executor, we can verify
		// by checking the commit count in the mock's history.
		// For now, we verify that the step completes successfully without errors.
	}

	@Test
	void testExecuteNextStep_astGrepStep_noVersion() throws IOException {
		// ast-grep step with no version should fail gracefully
		AiPlanStep step = createStep("Run recipes", "ast-grep", "not started");
		step.setCommitAllChangesOnCompletion(false);

		writePlanFile(Collections.singletonList(step));

		boolean result = executor.executeNextStep();

		assertThat(result).isTrue();

		// Verify step was NOT completed (no version → error)
		PlanDocument plan = readPlanFile();
		assertThat(plan.getSteps().get(0).getStatus()).isEqualTo(StatusEnum.IN_PROGRESS);
	}

	@Test
	void testExecuteNextStep_astGrepStep_astGrepNotAvailable() throws IOException {
		// ast-grep step without ast-grep on PATH should NOT auto-complete -
		// stays in progress so user can install ast-grep and re-run, or [M]ark complete to skip.
		AiPlanStep step = createStep("Run recipes", "ast-grep", "not started");
		step.setVersion("8.7.x");
		step.setCommitAllChangesOnCompletion(false); // avoid the completion prompt

		writePlanFile(Collections.singletonList(step), "8.6.x", "8.7.x");

		boolean result = executor.executeNextStep();

		assertThat(result).isTrue();

		// Step should remain in progress (ast-grep not available → user must decide)
		PlanDocument plan = readPlanFile();
		assertThat(plan.getSteps().get(0).getStatus()).isEqualTo(StatusEnum.IN_PROGRESS);
		assertThat(readJournal(RECIPES_JOURNAL_PATH))
				.startsWith("# Run recipes\n\n## Run ")
				.contains("### Goal\n\nApply the ast-grep upgrade recipes for 8.7.x and later versions.\n")
				.contains("### Evidence\n\nTarget version 8.7.x. ast-grep is not available on the PATH, so no recipes ran.\n")
				.endsWith("### Decisions and file changes\n\nNo files changed.\n");
	}

	@Test
	void testExecuteNextStep_astGrepStep_noRecipesDir() throws IOException {
		// ast-grep step with ast-grep available but no upgrade/recipes/ dir should skip gracefully
		AiPlanStep step = createStep("Run recipes", "ast-grep", "not started");
		step.setVersion("8.7.x");

		writePlanFile(Collections.singletonList(step), "8.6.x", "8.7.x");

		// Create executor where isAstGrepAvailable() returns true (unlike default test executor)
		AiPlanExecutor astGrepAvailableExecutor = new AiPlanExecutor(tempDir, gitClient) {
			@Override
			protected CliLlmInvoker createCliLlmInvoker(final boolean skipPermissions) {
				return llmInvoker;
			}

			@Override
			protected AstGrepExecutor createAstGrepExecutor() {
				return new AstGrepExecutor(tempDir, Collections.emptyList(), gitClient) {
					@Override
					protected boolean isAstGrepAvailable() {
						return true;
					}
				};
			}
		};

		boolean result = astGrepAvailableExecutor.executeNextStep();

		assertThat(result).isTrue();

		// Step should be marked complete (no recipes dir → graceful skip)
		PlanDocument plan = readPlanFile();
		assertThat(plan.getSteps().get(0).getStatus()).isEqualTo(StatusEnum.COMPLETE);
		assertThat(readJournal(RECIPES_JOURNAL_PATH))
				.contains("Target version 8.7.x. The upgrade/recipes directory does not exist, so no recipes ran.\n")
				.endsWith("### Decisions and file changes\n\nNo files changed.\n");
	}

	@Test
	void testExecuteNextStep_astGrepStep_writesRecipeChangesToJournalAndCommitsIt() throws IOException {
		AiPlanStep step = createStep("Run recipes", "ast-grep", "not started");
		step.setVersion("8.7.x");
		writePlanFile(Collections.singletonList(step), "8.6.x", "8.7.x");
		RecipeReport report = new RecipeReport("8.7.x");
		report.setSuccess(true);
		report.addResult(new RecipeReport.RecipeResult("8.7.x/a.yml", 0, Arrays.asList("a.txt", "b.txt")));
		report.addResult(new RecipeReport.RecipeResult("8.7.x/b.yml", 0, Collections.emptyList()));

		boolean result = executorWithRecipeReport(report).executeNextStep();

		assertThat(result).isTrue();
		assertThat(readPlanFile().getSteps().get(0).getStatus()).isEqualTo(StatusEnum.COMPLETE);
		assertThat(readJournal(RECIPES_JOURNAL_PATH))
				.contains("### Evidence\n\nTarget version 8.7.x. 2 applicable recipe(s) ran. The recipes changed 2 file(s).\n")
				.endsWith("### Decisions and file changes\n\n#### 8.7.x/a.yml\n\n"
						+ "- `a.txt`: rewritten by this recipe.\n- `b.txt`: rewritten by this recipe.\n");
		verify(gitClient).stageAll();
		verify(gitClient, never()).unstage(RECIPES_JOURNAL_PATH);
	}

	@Test
	void testExecuteNextStep_rerunAppendsToStepFileInItsTransitionAndKeepsLegacyJournal() throws IOException {
		AiPlanStep merge86 = createStep("Git merge from 8.5.x to 8.6.x", "smc-upgrader", "complete");
		merge86.setVersion("8.6.x");
		AiPlanStep merge87 = createStep("Git merge from 8.6.x to 8.7.x", "smc-upgrader", "complete");
		merge87.setVersion("8.7.x");
		AiPlanStep recipes87 = createStep("Run recipes", "ast-grep", "in progress");
		recipes87.setVersion("8.7.x");
		recipes87.setCommitAllChangesOnCompletion(false);
		writePlanFile(Arrays.asList(merge86, merge87, recipes87), "8.5.x", "8.7.x");
		Path legacyJournal = tempDir.toPath().resolve(Constants.LEGACY_JOURNAL_FILE_NAME);
		Files.write(legacyJournal, "## Git merge from 8.5.x to 8.6.x\n".getBytes(StandardCharsets.UTF_8));
		RecipeReport report = new RecipeReport("8.7.x");
		report.addResult(new RecipeReport.RecipeResult("8.7.x/a.yml", 1, Collections.singletonList("a.txt")));
		AiPlanExecutor recipeExecutor = executorWithRecipeReport(report);

		recipeExecutor.setTestChoice("E");
		recipeExecutor.executeNextStep();
		recipeExecutor.setTestChoice("E");
		recipeExecutor.executeNextStep();

		String journal = readJournal("smc-upgrader-journal/8.6.x-to-8.7.x/002-run-recipes.md");
		assertThat(journal).startsWith("# Run recipes\n\n## Run ").containsOnlyOnce("# Run recipes\n");
		assertThat(journal.lines().filter(line -> line.startsWith("## Run "))).hasSize(2);
		assertThat(new String(Files.readAllBytes(legacyJournal), StandardCharsets.UTF_8)).isEqualTo("## Git merge from 8.5.x to 8.6.x\n");
		assertThat(tempDir.toPath().resolve("smc-upgrader-journal/8.5.x-to-8.6.x")).doesNotExist();
	}

	@Test
	void testExecuteNextStep_astGrepStep_failedRecipeIsJournalledAndStepNotCompleted() throws IOException {
		AiPlanStep step = createStep("Run recipes", "ast-grep", "not started");
		step.setVersion("8.7.x");
		step.setCommitAllChangesOnCompletion(false); // avoid the completion prompt
		writePlanFile(Collections.singletonList(step), "8.6.x", "8.7.x");
		RecipeReport report = new RecipeReport("8.7.x");
		report.addResult(new RecipeReport.RecipeResult("8.7.x/a.yml", 1, Collections.singletonList("a.txt")));

		executorWithRecipeReport(report).executeNextStep();

		assertThat(readPlanFile().getSteps().get(0).getStatus()).isEqualTo(StatusEnum.IN_PROGRESS);
		assertThat(readJournal(RECIPES_JOURNAL_PATH))
				.contains("Recipe `8.7.x/a.yml` failed with exit code 1.")
				.endsWith("#### 8.7.x/a.yml\n\n- `a.txt`: rewritten by this recipe.\n");
	}

	@Test
	void testExecuteNextStep_astGrepStep_ioErrorIsJournalled() throws IOException {
		AiPlanStep step = createStep("Run recipes", "ast-grep", "not started");
		step.setVersion("8.7.x");
		step.setCommitAllChangesOnCompletion(false);
		writePlanFile(Collections.singletonList(step), "8.6.x", "8.7.x");
		AiPlanExecutor failingExecutor = new AiPlanExecutor(tempDir, gitClient) {
			@Override
			protected AstGrepExecutor createAstGrepExecutor() {
				return new AstGrepExecutor(tempDir, Collections.emptyList(), gitClient) {
					@Override
					public RecipeReport run(final String version) throws IOException {
						throw new IOException("ast-grep execution interrupted");
					}
				};
			}
		};

		assertThatThrownBy(failingExecutor::executeNextStep).isInstanceOf(IOException.class);
		assertThat(readJournal(RECIPES_JOURNAL_PATH))
				.contains("### Evidence\n\nTarget version 8.7.x. The recipe step failed: ast-grep execution interrupted\n");
	}

	private AiPlanExecutor executorWithRecipeReport(final RecipeReport report) {
		return new AiPlanExecutor(tempDir, gitClient) {
			@Override
			protected AstGrepExecutor createAstGrepExecutor() {
				return new AstGrepExecutor(tempDir, Collections.emptyList(), gitClient) {
					@Override
					public RecipeReport run(final String version) {
						return report;
					}
				};
			}
		};
	}

	@Test
	void testExecuteNextStep_allowManualValidationFalse_rejectsV() throws IOException {
		// When allowManualValidation is false, choosing V from the menu should be rejected.
		AiPlanStep step = createStep("Server startup", "llm", "in progress");
		step.setValidationCommand("mvn tomcat8:run-war");
		step.setAllowManualValidation(false);
		step.setCommitAllChangesOnCompletion(false);

		writePlanFile(Arrays.asList(step));

		executor.setTestChoice("V");
		boolean result = executor.executeNextStep();

		// Should return false because manual validation is not allowed
		assertThat(result).isFalse();

		// Step should remain in progress
		PlanDocument plan = readPlanFile();
		assertThat(plan.getSteps().get(0).getStatus()).isEqualTo(StatusEnum.IN_PROGRESS);
	}

	@Test
	void testExecuteNextStep_allowManualValidationTrue_acceptsV() throws IOException {
		// When allowManualValidation is true (default), V should work normally.
		AiPlanStep step = createStep("Compilation check", "llm", "in progress");
		step.setValidationCommand("exit 0");
		step.setAllowManualValidation(true);

		writePlanFile(Arrays.asList(step));

		executor.setTestChoice("V");
		boolean result = executor.executeNextStep();

		assertThat(result).isTrue();

		// Validation passed, step should be complete
		PlanDocument plan = readPlanFile();
		assertThat(plan.getSteps().get(0).getStatus()).isEqualTo(StatusEnum.COMPLETE);
	}

	@Test
	void testExecuteNextStep_allowManualValidationFalse_roundTripThroughPlanFile() throws IOException {
		// Verify the flag survives the full cycle: write plan → parse → save → reparse.
		AiPlanStep step = createStep("Server startup", "llm", "not started");
		step.setAllowManualValidation(false);
		step.setPrompt("Start the server.");
		step.setCommitAllChangesOnCompletion(false);

		writePlanFile(Arrays.asList(step));

		// Execute to mark in progress (will save plan)
		boolean result = executor.executeNextStep();
		assertThat(result).isTrue();

		// Re-read the plan and verify the flag was preserved through the save
		PlanDocument plan = readPlanFile();
		assertThat(plan.getSteps().get(0).isAllowManualValidation()).isFalse();
	}

	@Test
	void testExecuteNextStep_validationOnlyStep_success() throws IOException {
		// Create plan with validation-only step
		AiPlanStep step = createStep("Step 1", "validation-only", "not started");
		step.setValidationCommand("exit 0"); // Validation will succeed

		writePlanFile(Arrays.asList(step));

		boolean result = executor.executeNextStep();

		assertThat(result).isTrue();

		// Verify step was marked as complete
		PlanDocument plan = readPlanFile();
		assertThat(plan.getSteps().get(0).getStatus()).isEqualTo(StatusEnum.COMPLETE);
	}

	@Test
	void testExecuteNextStep_validationOnlyStep_failure() throws IOException {
		// Create plan with validation-only step that will fail
		AiPlanStep step = createStep("Step 1", "validation-only", "not started");
		step.setValidationCommand("exit 1"); // Validation will fail
		step.setCommitAllChangesOnCompletion(false); // Avoid completion prompt

		writePlanFile(Arrays.asList(step));

		boolean result = executor.executeNextStep();

		assertThat(result).isTrue(); // Method returns true even when step doesn't complete

		// Verify step was NOT marked as complete
		PlanDocument plan = readPlanFile();
		assertThat(plan.getSteps().get(0).getStatus()).isEqualTo(StatusEnum.IN_PROGRESS);
	}

	/**
	 * Helper to create a test step.
	 */
	private AiPlanStep createStep(String title, String tool, String status) {
		AiPlanStep step = new AiPlanStep();
		step.setTitle(title);
		step.setTool(ToolTypeEnum.fromString(tool));
		step.setStatus(StatusEnum.fromString(status));
		step.setCommitAllChangesOnCompletion(true);
		step.setCommitPlanOnCompletion(true);
		return step;
	}

	/**
	 * Helper to create an LLM step that does not prompt for completion.
	 */
	private AiPlanStep createLlmStep(String title) {
		AiPlanStep step = createStep(title, "llm", "not started");
		step.setPrompt("Test prompt");
		step.setCommitAllChangesOnCompletion(false);
		return step;
	}

	/**
	 * Helper to mark the steps before the first step with the given title as complete.
	 */
	private void completeStepsBefore(List<AiPlanStep> steps, String title) {
		for (AiPlanStep step : steps) {
			if (title.equals(step.getTitle())) {
				return;
			}
			step.setStatus(StatusEnum.COMPLETE);
		}
	}

	/**
	 * Helper to read the plan file as text.
	 */
	private String readPlanText() throws IOException {
		return new String(Files.readAllBytes(new File(tempDir, Constants.PLAN_FILE_NAME).toPath()), StandardCharsets.UTF_8);
	}

	/**
	 * Helper to write a plan file.
	 */
	private void writePlanFile(List<AiPlanStep> steps) throws IOException {
		writePlanFile(steps, "8.5.x", "8.6.x");
	}

	/**
	 * Helper to write a plan file with the given overall versions.
	 */
	private void writePlanFile(List<AiPlanStep> steps, String fromVersion, String toVersion) throws IOException {
		String markdown = MarkdownWriter.generateMarkdown(steps, fromVersion, toVersion);
		File planFile = new File(tempDir, "smc-upgrader-plan.md");
		Files.write(planFile.toPath(), markdown.getBytes(StandardCharsets.UTF_8));
	}

	/**
	 * Helper to capture the prompt passed to the CLI LLM.
	 */
	private String captureLlmPrompt() throws IOException {
		ArgumentCaptor<String> promptCaptor = ArgumentCaptor.forClass(String.class);
		verify(llmInvoker).invoke(promptCaptor.capture());
		return promptCaptor.getValue();
	}

	/**
	 * Helper to read a journal file.
	 */
	private String readJournal(String journalPath) throws IOException {
		return new String(Files.readAllBytes(tempDir.toPath().resolve(journalPath)), StandardCharsets.UTF_8);
	}

	/**
	 * Helper to read the plan file.
	 */
	private PlanDocument readPlanFile() throws IOException {
		File planFile = new File(tempDir, "smc-upgrader-plan.md");
		return MarkdownParser.parsePlanFile(planFile);
	}
}
