/*******************************************************************************
 * Copyright (c) 2026 MSR Software GmbH
 *
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * http://www.eclipse.org/legal/epl-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0 AND CC0-1.0
 *
 * AI Disclosure: This file was largely generated with Anthropic Claude.
 * The AI-generated portions are made available under CC0-1.0.
 *
 * Contributors:
 *   Andrii Kozhushko - initial API and implementation and/or initial documentation
 *******************************************************************************/
package org.eclipse.fordiac.ide.test.library;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;

import org.eclipse.core.runtime.NullProgressMonitor;
import org.eclipse.core.runtime.OperationCanceledException;
import org.eclipse.fordiac.ide.library.internal.ArchiveLocks;
import org.junit.jupiter.api.Test;

/**
 * Checks the locks that keep the catalogue and the installation from using the
 * same archive file at the same time.
 */
@SuppressWarnings("static-method")
class ArchiveLocksTest {

	private static final String NAME = "org.eclipse.fordiac.test.archivelocks"; //$NON-NLS-1$

	private static final Duration TIMEOUT = Duration.ofSeconds(30);

	@Test
	void aWaitingThreadGetsTheLockBeforeTheHolderTakesItAgain() {
		assertTimeoutPreemptively(TIMEOUT, () -> {
			// a holder that takes the lock again at once overtakes the waiter, if the lock
			// is not fair: repeat to see it
			for (int round = 0; round < 20; round++) {
				assertEquals(List.of("waiter", "holder"), takeTheLockAgain(), "round " + round); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
			}
		});
	}

	@Test
	void aCancelledWaitLeavesTheQueue() {
		assertTimeoutPreemptively(TIMEOUT, () -> {
			final ArchiveLocks.Held holder = ArchiveLocks.lock(NAME, null);
			assertTrue(cancelledWait(NAME) instanceof OperationCanceledException);

			// the cancelled waiter does not hold the lock or keep others waiting
			holder.close();
			ArchiveLocks.lock(NAME, null).close();
		});
	}

	@Test
	void aNameInAnotherCaseUsesTheSameLock() {
		assertTimeoutPreemptively(TIMEOUT, () -> {
			try (ArchiveLocks.Held holder = ArchiveLocks.lock(NAME, null)) {
				assertTrue(cancelledWait(NAME.toUpperCase(Locale.ROOT)) instanceof OperationCanceledException);
			}
		});
	}

	@Test
	void anInterruptedWaitIsACancellation() {
		assertTimeoutPreemptively(TIMEOUT, () -> {
			final AtomicReference<Throwable> failure = new AtomicReference<>();
			try (ArchiveLocks.Held holder = ArchiveLocks.lock(NAME, null)) {
				final Thread waiter = new Thread(() -> {
					try (ArchiveLocks.Held held = ArchiveLocks.lock(NAME, null)) {
						failure.set(new AssertionError("the interrupted wait took the lock")); //$NON-NLS-1$
					} catch (final OperationCanceledException e) {
						failure.set(e);
					}
				});
				waiter.start();
				awaitWaiting(waiter);
				waiter.interrupt();
				waiter.join();
				assertTrue(failure.get() instanceof OperationCanceledException, String.valueOf(failure.get()));
			}
		});
	}

	/**
	 * Another thread waits for the lock held by the caller until its progress
	 * monitor is cancelled.
	 *
	 * @return how its wait ended
	 */
	private static Throwable cancelledWait(final String name) throws InterruptedException {
		final NullProgressMonitor monitor = new NullProgressMonitor();
		final AtomicReference<Throwable> result = new AtomicReference<>();
		final Thread waiter = new Thread(() -> {
			try (ArchiveLocks.Held held = ArchiveLocks.lock(name, monitor)) {
				result.set(new AssertionError("the cancelled wait took the lock")); //$NON-NLS-1$
			} catch (final OperationCanceledException e) {
				result.set(e);
			}
		});
		waiter.start();
		awaitWaiting(waiter);
		monitor.setCanceled(true);
		waiter.join();
		return result.get();
	}

	/**
	 * One thread holds the lock and another waits for it. The holder releases it
	 * and takes it again at once.
	 *
	 * @return the order in which they got the lock
	 */
	private static List<String> takeTheLockAgain() throws InterruptedException {
		final List<String> order = new CopyOnWriteArrayList<>();
		final ArchiveLocks.Held first = ArchiveLocks.lock(NAME, null);
		final Thread waiter = new Thread(() -> {
			try (ArchiveLocks.Held held = ArchiveLocks.lock(NAME, null)) {
				order.add("waiter"); //$NON-NLS-1$
			}
		});
		waiter.start();
		awaitWaiting(waiter);
		first.close();
		try (ArchiveLocks.Held again = ArchiveLocks.lock(NAME, null)) {
			order.add("holder"); //$NON-NLS-1$
		}
		waiter.join();
		return order;
	}

	private static void awaitWaiting(final Thread thread) throws InterruptedException {
		while (thread.getState() != Thread.State.TIMED_WAITING) {
			Thread.sleep(1);
		}
	}
}
