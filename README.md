# Overview

`smc-upgrader` upgrades an Elastic Path Self-Managed Commerce codebase to a given version.

It has the following benefits:

* Ensures the upgrade is performed via the approach recommended by Elastic Path.
* Can upgrade from and to any version of Elastic Path Self-Managed Commerce.
* Supports consuming all latest patches for your current version without performing a full version upgrade.
* Reconciles conflicts caused by the presence of Elastic Path post-release patches.
* AI Assist Mode uses a CLI-based LLM (Claude Code by default) to guide you through virtually the entire upgrade process -- from merging and conflict resolution to compilation failures, test failures, schema updates, and more.

# Prerequisites

* `java` on the PATH (Java 17 JRE or later).
* On Windows: [Git for Windows](https://git-scm.com/download/win). It provides the `sh.exe` that `smc-upgrader` uses to run commands. You can run `smc-upgrader` from Command Prompt, PowerShell, or Git Bash.
* Access to the Elastic Path Self-Managed Commerce repository at `code.elasticpath.com`. See [Connecting to code.elasticpath.com](#connecting-to-codeelasticpathcom).
* For AI Assist Mode only: a CLI-based LLM. By default this is [Claude Code](https://code.claude.com/docs/en/quickstart), which requires a [paid Claude plan](https://claude.com/pricing). To use a different CLI LLM, see [Configuring the CLI LLM](#configuring-the-cli-llm). On Windows, the Claude Code native installer puts `claude.exe` in `%USERPROFILE%\.local\bin`, which you may need to add to the PATH.
* For AI Assist Mode only: `mvn` on the PATH. Validation steps run Maven in the project being upgraded.
* For AI Assist Mode only, optional: [ast-grep](https://ast-grep.github.io/) 0.50.0 or later. See [Automated upgrade recipes](#automated-upgrade-recipes-ast-grep).

# Installation and Setup

1. Choose an installation option:
    * [Homebrew installation](#homebrew-installation) is usually the best choice for Mac users. Homebrew will also keep the `smc-upgrader` up-to-date automatically.
    * [Binary installation](#binary-installation) works for all operating systems that support Java. When new versions are released, they will need to be updated manually.
    * [Build from source](#build-from-source) is an option for users who may want to modify the tool behavior.
2. [Connect to code.elasticpath.com](#connect-to-codeelasticpathcom)

## Homebrew installation

1. Tap the `smc-upgrader`'s formula repository:

    ```
    brew tap elasticpath/smc-upgrader
    ```

1. Install `smc-upgrader`:

    ```
    brew install smc-upgrader
    ```

1. Validate the installation by checking the version:
    ```
    smc-upgrader --help
    ```

## Binary installation

1. Go to [`smc-upgrader` releases](https://github.com/elasticpath/smc-upgrader/releases) and check for currently available releases.
1. Download the required zip file and place it into a folder, such as `~/tools/smc-upgrader`.
1. Extract the downloaded file, replacing `<version>` with the release version:

    ```
    unzip smc-upgrader-<version>.zip
    ```

1. Set up an alias or shortcut:

    * On macOS or Linux, create an alias. To make it permanent, add it to your `~/.bash_profile`.

        ```
        alias smc-upgrader='java -jar ~/tools/smc-upgrader/smc-upgrader-<version>-jar-with-dependencies.jar'
        ```

    * On Windows with Git Bash, create an alias. To make it permanent, add it to your `~/.bashrc`.

        ```
        alias smc-upgrader='java -jar /c/Users/<user>/tools/smc-upgrader/smc-upgrader-<version>-jar-with-dependencies.jar'
        ```

    * On Windows with Command Prompt or PowerShell, create a `smc-upgrader.cmd` file on your PATH:

        ```
        @echo off
        set SMC_UPGRADER_JAR=C:\path\to\smc-upgrader\smc-upgrader-<version>-jar-with-dependencies.jar
        java -jar "%SMC_UPGRADER_JAR%" %*
        ```

1. Execute `smc-upgrader --help` to verify the installation.

## Build from source

1. Clone and build the project source as shown in the following example:

    ```
    cd ~/git
    git clone git@github.com:elasticpath/smc-upgrader.git
    cd smc-upgrader
    ./smc-upgraderw clean install
    ```

    On Windows, the same command works from Git Bash. From Command Prompt or PowerShell, run `smc-upgraderw.cmd clean install`. The wrapper requires `JAVA_HOME` to point to a Java 17 or later JDK.

1. Set up an alias or shortcut, replacing `<version>` with the version of the jar in `target/` (for example, `2.3.2-SNAPSHOT`):

    * On macOS or Linux, create an alias. To make it permanent, add it to your `~/.bash_profile`.

        ```
        alias smc-upgrader='java -jar ~/git/smc-upgrader/target/smc-upgrader-<version>-jar-with-dependencies.jar'
        ```

    * On Windows with Git Bash, create an alias. To make it permanent, add it to your `~/.bashrc`.

        ```
        alias smc-upgrader='java -jar /c/Users/<user>/git/smc-upgrader/target/smc-upgrader-<version>-jar-with-dependencies.jar'
        ```

    * On Windows with Command Prompt or PowerShell, create a `smc-upgrader.cmd` file on your PATH:

        ```
        @echo off
        set SMC_UPGRADER_JAR=C:\path\to\git\smc-upgrader\target\smc-upgrader-<version>-jar-with-dependencies.jar
        java -jar "%SMC_UPGRADER_JAR%" %*
        ```

1. Execute `smc-upgrader --help` to verify the installation.

## Connect to code.elasticpath.com

`smc-upgrader` fetches upgrade commits from the Elastic Path Self-Managed Commerce repository at `code.elasticpath.com`. Before you can use the tool, you need to set up authenticated access to that repository over SSH or HTTPS.

Complete these steps once per machine. The first `smc-upgrader` run will fail at the fetch step if any of them is skipped.

### 1. Verify browser access

Open [https://code.elasticpath.com/ep-commerce/ep-commerce](https://code.elasticpath.com/ep-commerce/ep-commerce) and log in.

If you do not have credentials, or your account cannot access the repository, contact Elastic Path Customer Support (access@elasticpath.com) to request access before continuing.

### 2. Generate an SSH key pair

Generate an SSH key pair (skip this step if you already have one you want to reuse):

```shell
ssh-keygen -t rsa -b 4096 -f ~/.ssh/id_rsa_smc
```

### 3. Add the public key to your GitLab account

Copy the contents of `~/.ssh/id_rsa_smc.pub` and add it as a new SSH key on your `code.elasticpath.com` account at [https://code.elasticpath.com/-/user_settings/ssh_keys](https://code.elasticpath.com/-/user_settings/ssh_keys).

### 4. Configure SSH to use the key for code.elasticpath.com

Add the following block to your SSH config file so that this key is used whenever connecting to `code.elasticpath.com`:

```
Host code.elasticpath.com
    IdentityFile ~/.ssh/id_rsa_smc
    IdentitiesOnly yes
```

The SSH config file is at `~/.ssh/config` on macOS and Linux, and at `%USERPROFILE%\.ssh\config` on Windows. Create the file if it does not exist.

### 5. Add the Git remote

In your codebase, add `code.elasticpath.com` as a remote called `smc-upgrades`:

```shell
git remote add smc-upgrades git@code.elasticpath.com:ep-commerce/ep-commerce.git
```

If your network blocks SSH access to `code.elasticpath.com`, use HTTPS instead:

```shell
git remote add smc-upgrades https://code.elasticpath.com/ep-commerce/ep-commerce.git
```

### 6. Verify the connection

Run the following command to confirm that authentication and access are working:

```shell
git ls-remote smc-upgrades
```

If this prints a list of branches and tags, setup is complete. If it fails, see [Troubleshooting](#troubleshooting).

# AI Assist Mode Usage

AI Assist Mode uses a CLI-based LLM to guide you through the full upgrade. It can be used for version upgrades or to consume all the latest patches for your current version.

> **Important:** AI Assist Mode is not a fully automated process. Experienced developers must actively guide the LLM throughout the upgrade and carefully review all changes it makes. LLMs can make mistakes -- for example, it may replace important customer customizations with standard platform functionality rather than correctly merging the two. Do not treat any AI-generated change as correct without review.
>
> AI Assist Mode works best when the codebase has extensive automated regression tests that cover all custom functionality. These tests are the primary mechanism for detecting mistakes. If comprehensive test coverage is not present, AI Assist Mode may not be able to complete the upgrade successfully, and manual review effort will increase significantly.
>
> **Note on usage fees:** For most LLM CLI tools, usage is billed based on the number of tokens processed. Upgrading a large codebase may result in significant billing charges.

Typical workflow:

```shell
smc-upgrader --ai:start 8.7.x   # generate and commit smc-upgrader-plan.md
# review and edit smc-upgrader-plan.md
smc-upgrader --ai:continue      # run the next step; repeat until all steps are complete
# read the diff of each step commit with its file in smc-upgrader-journal/
```

## AI Assist Start

The tool generates a plan containing all required steps, which are executed one at a time. Steps cover the full upgrade workflow, including:

* Merging the upgraded platform codebase into your branch
* Resolving Git merge conflicts
* Fixing Maven validation and compilation failures
* Resolving unit test and integration test failures
* Handling schema update issues
* Resolving Cucumber test failures
* Fixing server startup problems

To start an AI-assisted upgrade, run:

```shell
smc-upgrader --ai:start <version>
```

Where `<version>` is the **target** version you want to upgrade to, such as `8.7.x`.

To consume all latest patches on your **current** version without performing a full version upgrade, pass your current version instead:

```shell
smc-upgrader --ai:start <current-version>
```

This step will generate an upgrade plan file named `smc-upgrader-plan.md` and commit it to Git with a commit message starting with `Generated upgrade plan`.

We recommend that you review the upgrade plan before continuing. You can add or remove steps, change prompts, or make any other required changes to the plan, which will be read by the tool for all subsequent operations.

## AI Assist Continue

Once you are ready to continue, run:

```shell
smc-upgrader --ai:continue
```

The tool will read the upgrade plan from `smc-upgrader-plan.md` and check to see if there are any steps in the `in progress` state. If it finds one, it will prompt the user to decide what they want to do next, as in the following example:

```text
INFO : Next step: Resolve all unit test failures
INFO :   Tool: llm
INFO :   Validation command: mvn clean install -DskipITests -DskipCucumberTests -T0.75C
INFO :
INFO : What would you like to do?
INFO :   [E] Execute this step
INFO :   [V] Verify that this step is complete
INFO :   [M] Mark this step as complete
INFO :   [X] Exit
```

| Option | Result |
|--------|--------|
| `E` | Runs the LLM again with the step's prompt. |
| `V` | Runs the validation command (may take a few minutes). If it succeeds, marks the step `complete` and exits. |
| `M` | Marks the step `complete` and exits. |
| `X` | Exits without changes. |

If there are no steps `in progress`, the tool will find the first `not started` step, change it to `in progress`, and execute the step automatically.

By default, the first step is to start merging from the Self-Managed Commerce repository. This step runs the same process as [Standard Mode](#standard-mode-usage), is completed automatically, and does not involve AI. For all other steps, the LLM CLI will be invoked with the prompt from the plan.

> **Note:** If your LLM CLI is Claude Code, you can interact with Claude Code normally, providing guidance or correcting mistakes. Claude Code may also ask for advice when it's not sure about the best way to proceed. When Claude Code appears to be done, type `/exit` to exit the interactive Claude Code tool.

When the LLM CLI exits, you will be prompted to decide what you want to do:

```text
INFO : The LLM CLI completed successfully.
INFO :
INFO : Was this step successfully completed?
INFO :   [Y/M] Mark this step as complete
INFO :   [V] Verify that this step is complete
INFO :   [N/X] Exit
INFO :
```

| Option | Result |
|--------|--------|
| `Y` / `M` | Marks the step `complete` and exits. |
| `V` | Runs the validation command (may take a few minutes). If it succeeds, marks the step `complete` and exits. |
| `N` / `X` | Exits without changes. |

You can then run `smc-upgrader --ai:continue` again to continue the current step or move on to the next step. Keep running this command until all steps are completed.

## Upgrade journal

Each LLM step, Git merge step and ast-grep recipe step writes a log for code reviewers in the `smc-upgrader-journal` folder, in the root of the codebase, next to `smc-upgrader-plan.md`. The folder has one subfolder for each version transition in the plan, named `<from>-to-<to>`, for example `8.5.x-to-8.6.x`. A patch consumption plan has a subfolder such as `8.7.x-to-8.7.x`. Each subfolder has one Markdown file for each step of that transition that ran. The file name is the position of the step in that transition, from `001`, then the step title in lowercase with each run of other characters replaced by `-`. A listing of a subfolder shows the steps in the order of the plan.

```
smc-upgrader-journal/
  8.5.x-to-8.6.x/
    001-git-merge-from-8-5-x-to-8-6-x.md
    005-resolve-all-compilation-issues.md
  8.6.x-to-8.7.x/
    001-git-merge-from-8-6-x-to-8-7-x.md
```

Each file starts with the step title as a level 1 heading. Each run of the step, including the first, adds a section with the heading `## Run <date and time>` at the end of the file. If you run a step again with `E`, the new run goes into the same file, after the earlier runs.

The file name comes from the plan at the time of the run. After a step runs, if you add, remove or reorder the steps before it in the same version transition, or change the title of the step, the next run of that step goes into a new file. For example, the new run goes into `006-resolve-all-compilation-issues.md` instead of `005-resolve-all-compilation-issues.md`. The earlier file stays in place, so read both files.

If you consume the latest patches again later on the same version, the new plan uses the same subfolder, for example `8.7.x-to-8.7.x`. A step with the same position and title as before adds its runs to the existing file. Use the date and time in each `## Run` heading to tell the runs apart.

A run of an LLM step has one level 3 heading for each problem, with the problem number and a short title. The problems are in the order that the LLM found them. Under each heading, the bullets are in this order:

- Module: the module that has the problem.
- Evidence: the exact error with file and line, and the platform file that the LLM compared.
- Assumptions: the assumptions that a reviewer must check. If there are none, this bullet is not present.
- Decisions and file changes: the fix and the rejected alternatives.
- Open items for human review: the items that a person must act on. If there are none, this bullet is not present.

For example:

```
# Resolve all compilation issues

## Run 2027-01-01 08:00

### Problem 1: Renamed class in ext-openjpa.xml

- Module: ext-core
- Evidence: `ext-openjpa.xml:26` names `JpaAdaptorOfSkuOptionValueImpl`. The 8.6.x upgrade notes say that this class is now `ProductSkuOptionValueImpl`.
- Assumptions: OpenJPA reads this list at run time, so an old name can cause a failure at startup.
- Decisions and file changes: No change yet, because the task is compile errors. Rejected: an edit outside that scope.
- Open items for human review: Decide whether to rename the class in `ext-openjpa.xml:26`.

### Problem 2: toPlainString() compile errors in address classes

- Module: ep-core
- Evidence: `CustomerAddressImpl.java:[27,7] error: CustomerAddressImpl is not abstract and does not override abstract method toPlainString() in Address`. Compared with `Address.java` in the 8.6.x release branch, which does not have this method.
- Decisions and file changes: Removed the `toPlainString()` declaration from `Address.java`. Rejected: restore the implementation in `AbstractAddressImpl`, because the platform removed the method.
```

The LLM writes the journal as it works. It adds each problem after it makes the change or decides not to make one, and before it starts the next problem. If a fix later proves wrong, the LLM adds a new problem that refers to the earlier one. If a step stops early, the journal has the problems that the LLM dealt with before the stop. The LLM never rewrites or shortens an entry, so a long step can produce a long run. If a run finds no problems, it says "No problems found."

A run of the Git merge step starts with a summary: the current version, the target branch and commit, and the number of merged, conflicted and changed files. If the step failed, the summary gives the error. After the summary, there is one level 3 heading for each phase that changed files, in this order: Git merge, Deterministic conflict resolution, and Outdated platform files. Under each heading, the bullets list the files that the phase changed, with the reason. For example, if a file had no local changes, the merge replaces it with the upstream version. If local and upstream changes overlap, Git adds conflict markers to the file. A file that the merge left in conflict and that a later phase resolved appears under both headings. On a large upgrade, a run of this step can list thousands of files.

A run of the ast-grep recipe step has the same structure. The summary gives the target version, the number of applicable recipes, each failed recipe with its exit code, and the number of changed files. If the step failed, or if no recipes ran, for example because ast-grep is not on the PATH, the summary gives the reason. After the summary, there is one level 3 heading for each recipe that changed files, in the order that the recipes ran. The heading is the recipe path relative to `upgrade/recipes`, for example `8.7.x/rename-cache-bean.yml`. If two recipes change the same file, the file appears under both recipes. If you run the step again with `E`, the new run lists only the files that each recipe changed in that run.

If a run of the Git merge step or the ast-grep recipe step changed no files, the summary is followed by "No files changed."

Runs from earlier versions of smc-upgrader keep their old format, with headings such as Goal and Evidence. If you run an old step again, the new run is added after them in the new format, so one file can have both formats.

When you mark a step complete, the tool commits the step's journal file with that step's code changes. Read the journal file of each step with the diff of its commit. Git merges, conflict resolution and ast-grep recipes never change the journal files.

If an upgrade of the codebase started with an earlier version of smc-upgrader, the single journal file `smc-upgrader-journal.md` stays in place as history. The tool does not change it, and new runs write to the `smc-upgrader-journal` folder.

# Standard Mode Usage

Standard Mode runs only the first step of AI Assist Mode (fetch, merge, and automated conflict resolution), without any LLM involvement. Use it if you want to resolve the remaining conflicts, build failures, and test failures yourself.

## Upgrading

`smc-upgrader` executes these steps:

1. Fetch step: Fetches the latest updates from the `release/<version>` branch of the `code.elasticpath.com` repository.
2. Merge step: Merges the `release/<version>` branch of the `code.elasticpath.com` repository into the current branch.
3. Resolve conflicts step: Iterates across each file with conflicts, checking to see if the file contents of the latest commit matches a commit in a `code.elasticpath.com` branch. If it does, resolves the conflict using the `code.elasticpath.com` version of the file.
4. Resolve diffs step: Iterates across each file in the repo, checking to see if the file contents of the latest commit matches a commit in a `code.elasticpath.com` branch. If it does, overwrites the file contents with the `code.elasticpath.com` file contents.

This can be started by running:

```
smc-upgrader 8.5.x
```

To revert Elastic Path post-release patches before the merge, pass `--revert-patches`. This step is disabled by default.

Once you have finished resolving all conflicts, you can complete the merge by running:

```
git merge --continue
```

Alternately, you can cancel the merge with:

```
git merge --abort
```

If you prefer to start the merge manually, and then only have `smc-upgrader` attempt to resolve conflicts automatically, use this command:

```
smc-upgrader --no-merge 8.5.x
```

# Advanced Configuration

## Automated upgrade recipes (ast-grep)

AI Assist Mode includes an automated recipe step that applies deterministic code transformations via [ast-grep](https://ast-grep.github.io/) before the LLM resolves compilation errors. This significantly reduces the number of issues the LLM needs to address.

The recipe step requires ast-grep 0.50.0 or later. Install ast-grep with one of:

```
brew install ast-grep
npm install --global @ast-grep/cli
pip install ast-grep-cli
```

On Windows, both the npm and pip installations work.

ast-grep is not required. If it is not installed on your PATH, or the installed version is older than 0.50.0, the recipe step does not fail the upgrade: it logs a warning, skips the automated transformations, and leaves the step in progress. You can either install or upgrade ast-grep and re-run `smc-upgrader --ai:continue` to apply the recipes, or skip the step entirely by marking it complete (`[M]`) at the prompt. Skipping simply means the LLM resolves more compilation issues manually instead of having them fixed deterministically up front.

## Configuring the CLI LLM

By default, AI Assist Mode invokes Claude Code as:

```text
claude --model sonnet '<prompt>'
```

When `--ai:skip-permissions` is used, `--dangerously-skip-permissions` is added before `--model`.

You can drive a different CLI-based LLM, or change how Claude Code is invoked, by creating a machine-wide configuration file at `~/.smc-upgrader.json` (`%USERPROFILE%\.smc-upgrader.json` on Windows). This file is shared by all project folders. When the file is absent, or any field is omitted, the defaults reproduce the behavior above exactly.

```json
{
  "llm": {
    "command": "{executable} {permissions} --model sonnet {prompt}",
    "executable": "claude",
    "skipPermissionsArg": "--dangerously-skip-permissions"
  }
}
```

The `command` is an invocation template with three placeholders:

* `{executable}` is replaced with the `executable` value. The `executable` is also the target of the availability check that runs before invocation, so the binary name is defined in one place. If you omit the `{executable}` placeholder from `command`, the availability check uses the first whitespace-delimited token of the command instead.
* `{permissions}` is replaced with `skipPermissionsArg` when `--ai:skip-permissions` is active, and removed otherwise.
* `{prompt}` is replaced with the prompt. This placeholder is **required**; if `command` omits it, the tool reports an error at startup. The tool single-quotes and shell-escapes the prompt for you, so do **not** add quotes around `{prompt}` in your template.

The model is configured inline within `command`, since model identifiers are tool-specific.

If the configured executable is not found on the `PATH`, the step fails with a clear error rather than proceeding.

For example, to drive GitHub Copilot CLI:

```json
{
  "llm": {
    "command": "{executable} {permissions} --prompt {prompt}",
    "executable": "copilot",
    "skipPermissionsArg": "--allow-all"
  }
}
```

With `--ai:skip-permissions`, this runs `copilot --allow-all --prompt '<prompt>'`.

> **Note:** The plan step prompts are authored and tuned for Claude Code. If you configure a different CLI LLM, the default prompts may not yield effective or optimal results, so you will likely need to customize the plan steps after generation. See [AI Assist Start](#ai-assist-start) for how to review and edit the generated `smc-upgrader-plan.md`.

# Command Line Options

```text
Usage: smc-upgrader [-dfhmrvV] [--ai:continue] [--ai:skip-permissions] [--ai:
                    start] [--[no-]clean-working-directory-check] [--[no-]
                    revert-patches] [-C=<workingDir>] [<version>]
Utility to apply Elastic Path Self-Managed Commerce updates to a codebase.
      [<version>]            The version of Elastic Path Self-Managed Commerce
                               to upgrade to. Optional when using --ai:start or
                               --ai:continue.
      --ai:continue          Continue AI-assisted upgrade from saved plan.
      --ai:skip-permissions  Skip permission prompts when invoking the
                               configured CLI LLM (passes the skip-permissions
                               argument, by default
                               --dangerously-skip-permissions for Claude Code;
                               configurable in ~/.smc-upgrader.json).
      --ai:start             Start AI-assisted upgrade mode and generate
                               upgrade plan. Requires version parameter.
  -C=<workingDir>            The working directory containing the git repo to
                               be upgraded. Defaults to the current working
                               directory.
      --[no-]clean-working-directory-check
                             Indicates whether to do a clean working directory
                               check. Enabled by default.
  -d, --[no-]resolve-diffs   Indicates whether to reconcile diffs between the
                               merged branch and the upstream contents. Enabled
                               by default.
  -f, --[no-]fetch           Indicates whether to fetch the latest updates from
                               the remote. Enabled by default.
  -h, --help                 Show this help message and exit.
  -m, --[no-]merge           Indicates whether to perform a merge. Enabled by
                               default.
  -r, --[no-]resolve-conflicts
                             Indicates whether to resolve merge conflicts.
                               Enabled by default.
      --[no-]revert-patches  Indicates whether to revert patches before
                               merging. Disabled by default.
  -v, --verbose              Enables debug logging.
  -V, --version              Print version information and exit.
```

# Troubleshooting

## Git merge fails: no common ancestor

Error: `Git merge failed. Usually this means that Git could not find a common ancestor commit between your branch and the Self Managed Commerce release branch.`

If `smc-upgrader` shows this error, it usually means that your Git repository was initialized using a snapshot of the source code, rather than by cloning from `code.elasticpath.com`. This will be the case if your project team started with SMC 7.0.1 or earlier, before the `code.elasticpath.com` public repository was available.

Follow these steps to create a common ancestor in your Git repository:

1. Browse to the [`code.elasticpath.com` repository](https://code.elasticpath.com/ep-commerce/ep-commerce/-/commits/main/?ref_type=HEADS) and make note of the SHA of the commit representing your current version of Self-Managed Commerce. For example, the SHA for SMC 8.5 is `08d434d4b7bc577c0b15f3b600dba4e6dc4a63fd`.
2. Ensure that you have followed the [Connecting to code.elasticpath.com](#connecting-to-codeelasticpathcom) steps and have a terminal window open in your source code folder.
3. Create a temporary branch containing the `code.elasticpath.com` release source code. Replace `${SHA}` with the SHA that you identified in step 1.

```shell
git checkout -b temp-branch ${SHA}
```

4. Switch back to your `main` or `develop` branch:

```shell
git checkout main
```

5. Create a feature branch for the upgrade:

```shell
git checkout -b smc-upgrade
```

6. Merge from the `temp-branch`, but throw away all the changes:

```shell
git merge --allow-unrelated-histories -s ours temp-branch
```

7. Delete the `temp-branch`:

```shell
git branch -D temp-branch
```

8. Run `smc-upgrader` normally, using either [AI Assist Mode](#ai-assist-mode-usage) or [Standard Mode](#standard-mode-usage).

You should only have to do this once; future uses of the tool should work without issue.

## SSH authentication fails with "No keys found in identity" or "Cannot log in"

This usually means one of the prerequisites in [Connecting to code.elasticpath.com](#connecting-to-codeelasticpathcom) is missing or misconfigured. Common causes:

* The public key has not been added to your `code.elasticpath.com` GitLab account.
* `~/.ssh/config` does not bind the configured key to `Host code.elasticpath.com`, so SSH is offering a different key.
* Your account does not have access to the `ep-commerce/ep-commerce` repository. Confirm by opening [https://code.elasticpath.com/ep-commerce/ep-commerce](https://code.elasticpath.com/ep-commerce/ep-commerce) in a browser; if you cannot access it there, contact Elastic Path Customer Support.

## Windows: "The configured CLI LLM executable 'claude' is not available on the PATH"

Claude Code is not installed, or its folder is not on the PATH. With the native installer, add `%USERPROFILE%\.local\bin` to the PATH. With npm, add the npm global folder (shown by `npm prefix -g`). Open a new terminal and confirm that `claude --version` works.

## Windows: "mvn: command not found" during a validation step

Maven is not on the PATH. Install Maven, add its `bin` folder to the PATH, open a new terminal, and confirm that `mvn --version` works.

## Windows: "A POSIX shell (sh.exe) was not found"

Git for Windows is not installed, or `git` is not on the PATH. Install [Git for Windows](https://git-scm.com/download/win), open a new terminal, and confirm that `git --version` works.

## Windows: "JAVA_HOME not found" when building from source

`smc-upgraderw.cmd` requires `JAVA_HOME` to point to a Java 17 or later JDK. Set it in System Properties > Environment Variables, then open a new terminal.
