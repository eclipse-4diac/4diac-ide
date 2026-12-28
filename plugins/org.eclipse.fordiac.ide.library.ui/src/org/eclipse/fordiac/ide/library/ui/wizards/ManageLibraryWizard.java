/*******************************************************************************
 * Copyright (c) 2026 Primetals Technologies Austria GmbH, Osoft e.U., MSR Software GmbH
 *
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * http://www.eclipse.org/legal/epl-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0
 *
 * Contributors:
 * 	Mario Kastner - initial API and implementation and/or initial documentation
 * 	Michael Oberlehner - reuse the online catalogue of the manifest editor
 *   Andrii Kozhushko - hand the planned dependencies over to the changes
 *******************************************************************************/
package org.eclipse.fordiac.ide.library.ui.wizards;

import java.lang.reflect.InvocationTargetException;
import java.util.List;
import java.util.stream.Stream;

import org.eclipse.core.resources.IProject;
import org.eclipse.core.runtime.CoreException;
import org.eclipse.core.runtime.ILog;
import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.IStatus;
import org.eclipse.fordiac.ide.library.LibraryChange;
import org.eclipse.fordiac.ide.library.LibraryChange.ChangeType;
import org.eclipse.fordiac.ide.library.LibraryResolver;
import org.eclipse.fordiac.ide.library.provider.OnlineLibraryProvider;
import org.eclipse.fordiac.ide.library.ui.Messages;
import org.eclipse.jface.dialogs.ErrorDialog;
import org.eclipse.jface.window.Window;
import org.eclipse.jface.wizard.IWizardPage;
import org.eclipse.jface.wizard.Wizard;
import org.eclipse.jface.wizard.WizardDialog;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.ui.actions.WorkspaceModifyOperation;
import org.osgi.framework.Version;

public class ManageLibraryWizard extends Wizard {
	private final IProject project;
	private final LibraryPlanningPage planningPage;
	private final LibraryChangePreviewPage previewPage;
	private List<LibraryChange> changesIncludingTransitive = List.of();

	public static int openDialog(final IProject project, final Shell shell) {
		return openDialog(project, shell, null);
	}

	/**
	 * Opens the wizard for a project.
	 *
	 * @param project   the project whose libraries are managed
	 * @param shell     the parent shell
	 * @param catalogue an online catalogue whose library sources the wizard
	 *                  reuses, e.g. the one of an open manifest editor, or
	 *                  {@code null} to look up the sources
	 * @return the return code of the dialog
	 */
	public static int openDialog(final IProject project, final Shell shell, final OnlineLibraryProvider catalogue) {
		if (project != null) {
			final ManageLibraryWizard wizard = new ManageLibraryWizard(project, catalogue);
			wizard.setWindowTitle("Manage Linked Libraries"); //$NON-NLS-1$
			final WizardDialog dialog = new WizardDialog(shell, wizard);
			dialog.setBlockOnOpen(false);
			dialog.setModal(false);
			dialog.create();
			return dialog.open();
		}
		return Window.CANCEL;
	}

	public ManageLibraryWizard(final IProject project) {
		this(project, null);
	}

	/**
	 * Creates the wizard.
	 *
	 * @param project   the project whose libraries are managed
	 * @param catalogue an online catalogue whose library sources the wizard
	 *                  reuses, or {@code null} to look up the sources
	 */
	public ManageLibraryWizard(final IProject project, final OnlineLibraryProvider catalogue) {
		this.project = project;
		this.planningPage = new LibraryPlanningPage(Messages.ManageLibraryWizard_PlannigPage_Titel, project,
				catalogue);
		this.previewPage = new LibraryChangePreviewPage(Messages.ManageLibraryWizard_PreviewPage_Titel);

	}

	@Override
	public boolean performFinish() {
		final IStatus status = planningPage.getResolveResult().status();
		if (!status.isOK()) {
			return false;
		}

		final WorkspaceModifyOperation libraryChangeOperation = new WorkspaceModifyOperation() {
			@Override
			protected void execute(final IProgressMonitor monitor) throws CoreException {
				LibraryChange.performChanges(changesIncludingTransitive, project, monitor);
			}
		};

		// the lookup of the versions can hold the lock of a library archive that
		// applying the changes needs: stop it, but do not wait for it
		planningPage.cancelRemoteVersionLookup();
		try {
			getContainer().run(false, true, libraryChangeOperation);
		} catch (final InvocationTargetException e) {
			ILog.get().error("Major error while applying library changes", e); //$NON-NLS-1$
			if (e.getCause() instanceof final CoreException coreException) {
				ErrorDialog.openError(getShell(), null, null, coreException.getStatus());
			}
			planningPage.restartRemoteVersionLookup();
			return false;
		} catch (final InterruptedException e) {
			// the operation was cancelled, the UI thread was not interrupted: it must not
			// be marked as interrupted, or waiting for an archive lock would fail at once
			planningPage.restartRemoteVersionLookup();
			return false;
		}

		return true;
	}

	@Override
	public void addPages() {
		super.addPages();
		addPage(planningPage);
		addPage(previewPage);
	}

	@Override
	public IWizardPage getNextPage(final IWizardPage page) {
		if (page == planningPage) {
			changesIncludingTransitive = getChangesIncludingTransitive();
			previewPage.setInput(changesIncludingTransitive);
		}
		return super.getNextPage(page);
	}

	private List<LibraryChange> getChangesIncludingTransitive() {
		final List<LibraryChange> selected = planningPage.getChanges();
		selected.forEach(this::setPlannedDependencies);
		final Stream<LibraryChange> importSet = LibraryResolver
				.deriveImportSet(planningPage.getResolveResult(), planningPage.getPlannedLinkedLibraries())
				.map(desc -> {
					final LibraryChange add = LibraryChange.createAdd(desc.symbolicName(), desc.version().toString());
					add.setPlannedDependencies(desc.dependencies());
					return add;
				});
		final Stream<LibraryChange> removeSet = LibraryResolver
				.deriveRemoveSet(planningPage.getResolveResult(), planningPage.getPlannedLinkedLibraries())
				.map(f -> LibraryChange.createRemove(f.symbolicName(), f.version().toString()));
		return Stream.concat(selected.stream(), Stream.concat(importSet, removeSet)).toList();
	}

	/**
	 * Hands the dependencies the plan showed for the target version over to the
	 * change: it installs only a version that declares them.
	 */
	private void setPlannedDependencies(final LibraryChange change) {
		if (change.getType() == ChangeType.ADD || change.getType() == ChangeType.UPDATE
				|| change.getType() == ChangeType.DOWNGRADE) {
			change.setPlannedDependencies(planningPage
					.getPlannedDependencies(change.getSymbolicName(), new Version(change.getTargetVersion()))
					.orElse(null));
		}
	}

}
