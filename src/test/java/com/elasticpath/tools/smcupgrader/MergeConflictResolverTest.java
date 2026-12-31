package com.elasticpath.tools.smcupgrader;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.File;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import org.eclipse.jgit.lib.IndexDiff;
import org.eclipse.jgit.revwalk.RevCommit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class MergeConflictResolverTest {
	private static final String UPSTREAM_REMOTE_NAME = "smc-upstream";
	private static final String PATH_1 = "bill-of-materials/pom.xml";
	private static final String PATH_2 = "commerce-engine/batch/ep-batch-processing/pom.xml";
	private static final String PATH_3 = "extensions/maven/individual-settings.xml";
	private static final String STEP_JOURNAL = "smc-upgrader-journal/8.5.x-to-8.6.x/001-git-merge-from-8-5-x-to-8-6-x.md";
	private static final String CONTENT_HASH_1 = "contentHash1";
	private static final String CONTENT_HASH_2 = "contentHash2";
	private static final String CONTENT_HASH_3 = "contentHash3";

	@Mock
	private GitClient gitClient;

	@Mock
	private RevCommit localCommit1;

	@Mock
	private RevCommit remoteCommit1;

	@Mock
	private RevCommit localCommit2;

	@Mock
	private RevCommit remoteCommit2;

	private AtomicInteger resolvedWithOurs;
	private AtomicInteger resolvedWithTheirs;

	private MergeConflictResolver mergeConflictResolver;

	@BeforeEach
	void setUp() {
		mergeConflictResolver = new MergeConflictResolver(gitClient) {
			@Override
			protected void resolveConflictOurs(final Change change) {
				resolvedWithOurs.getAndIncrement();
			}

			@Override
			protected void resolveConflictTheirs(final Change change) {
				resolvedWithTheirs.getAndIncrement();
			}
		};
		resolvedWithOurs = new AtomicInteger();
		resolvedWithTheirs = new AtomicInteger();
	}

	@Test
	void resolveMergeConflicts() {
		final Map<String, IndexDiff.StageState> conflicts = new HashMap<>();
		conflicts.put(PATH_1, IndexDiff.StageState.BOTH_ADDED);
		conflicts.put(PATH_2, IndexDiff.StageState.BOTH_MODIFIED);
		conflicts.put(PATH_3, IndexDiff.StageState.BOTH_MODIFIED);
		when(gitClient.getConflicts()).thenReturn(conflicts);

		final Set<IndexEntry> indexStatusEntries = new HashSet<>();
		indexStatusEntries.add(new IndexEntry(PATH_1, IndexEntry.Stage.THEIRS.ordinal(), UUID.randomUUID().toString()));
		indexStatusEntries.add(new IndexEntry(PATH_2, IndexEntry.Stage.THEIRS.ordinal(), UUID.randomUUID().toString()));
		indexStatusEntries.add(new IndexEntry(PATH_3, IndexEntry.Stage.THEIRS.ordinal(), UUID.randomUUID().toString()));
		when(gitClient.getStatusIndexEntries()).thenReturn(indexStatusEntries);

		when(gitClient.getLatestCommitForPath(PATH_2)).thenReturn(localCommit1);
		when(gitClient.getLatestCommitForPath(PATH_3)).thenReturn(localCommit2);

		when(gitClient.getContentHashOfPathAtCommit(eq(PATH_2), same(localCommit1))).thenReturn(Optional.of(CONTENT_HASH_1));
		when(gitClient.getContentHashOfPathAtCommit(eq(PATH_3), same(localCommit2))).thenReturn(Optional.of(CONTENT_HASH_2));

		final List<RevCommit> authoritativeCommitsForPath2 = new ArrayList<>();
		authoritativeCommitsForPath2.add(remoteCommit1);
		when(gitClient.getAllCommitsForPathInAllBranches(PATH_2, UPSTREAM_REMOTE_NAME)).thenReturn(authoritativeCommitsForPath2);

		final List<RevCommit> authoritativeCommitsForPath3 = new ArrayList<>();
		authoritativeCommitsForPath3.add(remoteCommit2);
		when(gitClient.getAllCommitsForPathInAllBranches(PATH_3, UPSTREAM_REMOTE_NAME)).thenReturn(authoritativeCommitsForPath3);

		when(gitClient.getContentHashOfPathAtCommit(eq(PATH_2), same(remoteCommit1))).thenReturn(Optional.of(CONTENT_HASH_1)); // Match localCommit1
		when(gitClient.getContentHashOfPathAtCommit(eq(PATH_3), same(remoteCommit2))).thenReturn(Optional.of(CONTENT_HASH_3)); // Don't match localCommit2

		final UpgradeReport report = new UpgradeReport();
		mergeConflictResolver.resolveMergeConflicts(UPSTREAM_REMOTE_NAME, report);

		assertThat(resolvedWithOurs.get())
				.as("Conflicts resolved with ours doesn't match expectation")
				.isEqualTo(1);
		assertThat(resolvedWithTheirs.get())
				.as("Conflicts resolved with theirs doesn't match expectation")
				.isEqualTo(1);
		assertThat(report.getConflictResolutionFileChanges()).containsExactly(
				"`" + PATH_2 + "`: replaced with theirs because its contents matched a known older platform version. (R-SAFE)");
		assertThat(report.getConflictPassChangeCount()).isEqualTo(1);
	}

	@Test
	void resolveMergeConflictsDeletesFileDeletedByThemOnlyWhenOurVersionIsKnown() {
		final Map<String, IndexDiff.StageState> conflicts = new HashMap<>();
		conflicts.put(PATH_1, IndexDiff.StageState.DELETED_BY_THEM);
		conflicts.put(PATH_2, IndexDiff.StageState.DELETED_BY_THEM);
		when(gitClient.getConflicts()).thenReturn(conflicts);

		final Set<IndexEntry> indexStatusEntries = new HashSet<>();
		indexStatusEntries.add(new IndexEntry(PATH_1, IndexEntry.Stage.OURS.ordinal(), UUID.randomUUID().toString()));
		indexStatusEntries.add(new IndexEntry(PATH_2, IndexEntry.Stage.OURS.ordinal(), UUID.randomUUID().toString()));
		when(gitClient.getStatusIndexEntries()).thenReturn(indexStatusEntries);

		when(gitClient.getLatestCommitForPath(PATH_1)).thenReturn(localCommit1);
		when(gitClient.getLatestCommitForPath(PATH_2)).thenReturn(localCommit2);
		when(gitClient.getContentHashOfPathAtCommit(eq(PATH_1), same(localCommit1))).thenReturn(Optional.of(CONTENT_HASH_1));
		when(gitClient.getContentHashOfPathAtCommit(eq(PATH_2), same(localCommit2))).thenReturn(Optional.of(CONTENT_HASH_2));

		when(gitClient.getAllCommitsForPathInAllBranches(PATH_1, UPSTREAM_REMOTE_NAME)).thenReturn(List.of(remoteCommit1));
		when(gitClient.getAllCommitsForPathInAllBranches(PATH_2, UPSTREAM_REMOTE_NAME)).thenReturn(List.of(remoteCommit2));
		when(gitClient.getContentHashOfPathAtCommit(eq(PATH_1), same(remoteCommit1))).thenReturn(Optional.of(CONTENT_HASH_1));
		when(gitClient.getContentHashOfPathAtCommit(eq(PATH_2), same(remoteCommit2))).thenReturn(Optional.of(CONTENT_HASH_3));

		final UpgradeReport report = new UpgradeReport();
		mergeConflictResolver.resolveMergeConflicts(UPSTREAM_REMOTE_NAME, report);

		assertThat(resolvedWithOurs.get()).isZero();
		assertThat(resolvedWithTheirs.get()).isEqualTo(1);
		assertThat(report.getConflictResolutionFileChanges()).containsExactly(
				"`" + PATH_1 + "`: deleted because the target release deleted it and our version matched a known platform version. (R-DEL)");
		assertThat(report.getConflictPassChangeCount()).isEqualTo(1);
	}

	@Test
	void resolveMergeConflictsSkipsUpgraderFiles() {
		final Map<String, IndexDiff.StageState> conflicts = new HashMap<>();
		conflicts.put(Constants.PLAN_FILE_NAME, IndexDiff.StageState.BOTH_MODIFIED);
		conflicts.put(Constants.LEGACY_JOURNAL_FILE_NAME, IndexDiff.StageState.BOTH_MODIFIED);
		conflicts.put(STEP_JOURNAL, IndexDiff.StageState.BOTH_MODIFIED);
		when(gitClient.getConflicts()).thenReturn(conflicts);

		final Set<IndexEntry> indexStatusEntries = new HashSet<>();
		indexStatusEntries.add(new IndexEntry(Constants.PLAN_FILE_NAME, IndexEntry.Stage.THEIRS.ordinal(), UUID.randomUUID().toString()));
		indexStatusEntries.add(new IndexEntry(Constants.LEGACY_JOURNAL_FILE_NAME, IndexEntry.Stage.THEIRS.ordinal(),
				UUID.randomUUID().toString()));
		indexStatusEntries.add(new IndexEntry(STEP_JOURNAL, IndexEntry.Stage.THEIRS.ordinal(), UUID.randomUUID().toString()));
		when(gitClient.getStatusIndexEntries()).thenReturn(indexStatusEntries);

		final UpgradeReport report = new UpgradeReport();
		mergeConflictResolver.resolveMergeConflicts(UPSTREAM_REMOTE_NAME, report);

		assertThat(resolvedWithOurs.get()).isZero();
		assertThat(resolvedWithTheirs.get()).isZero();
		assertThat(report.getConflictResolutionFileChanges()).isEmpty();
		assertThat(report.getConflictPassChangeCount()).isZero();
		verify(gitClient, never()).getLatestCommitForPath(anyString());
	}

	@Test
	void explainTheirsDescribesDeletions() {
		final Change deletedUpstream = new Change(PATH_1, ChangeType.DELETED, ChangeType.UPDATED, null, "ours", null);
		final Change addedByUs = new Change(PATH_1, null, ChangeType.CREATED, null, "ours", null);
		final Change bothAdded = new Change(PATH_1, ChangeType.CREATED, ChangeType.CREATED, "theirs", "ours", null);
		final Change bothDeleted = new Change(PATH_1, ChangeType.DELETED, ChangeType.DELETED, null, null, null);

		assertThat(MergeConflictResolver.explainTheirs(bothDeleted))
				.isEqualTo("deleted because both the target release and our branch deleted it. (R-DEL)");
		assertThat(MergeConflictResolver.explainTheirs(deletedUpstream))
				.isEqualTo("deleted because the target release deleted it and our version matched a known platform version. (R-DEL)");
		assertThat(MergeConflictResolver.explainTheirs(addedByUs))
				.isEqualTo("deleted because its contents matched a known older platform version. (R-SAFE)");
		assertThat(MergeConflictResolver.explainTheirs(bothAdded))
				.isEqualTo("replaced with theirs because its contents matched a known older platform version. (R-SAFE)");
	}

	@Test
	void resolveConflictTheirsReplacesBothAddedFile(@TempDir final File workingDir) {
		when(gitClient.getWorkingDir()).thenReturn(workingDir);
		final Change bothAdded = new Change(PATH_1, ChangeType.CREATED, ChangeType.CREATED, "theirs", "ours", null);

		new MergeConflictResolver(gitClient).resolveConflictTheirs(bothAdded);

		verify(gitClient).writeBlobContents(eq("theirs"), any(OutputStream.class));
		verify(gitClient).stage(PATH_1);
		verify(gitClient, never()).delete(anyString());
	}

	@Test
	void resolveConflictTheirsDeletesAddedByUsFile() {
		final Change addedByUs = new Change(PATH_1, null, ChangeType.CREATED, null, "ours", null);

		new MergeConflictResolver(gitClient).resolveConflictTheirs(addedByUs);

		verify(gitClient).delete(PATH_1);
		verify(gitClient, never()).stage(anyString());
	}
}