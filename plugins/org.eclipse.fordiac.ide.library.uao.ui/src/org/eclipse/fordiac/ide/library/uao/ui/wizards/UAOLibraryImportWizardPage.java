/*******************************************************************************
 * Copyright (c) 2026 Osoft e.U.
 *
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * http://www.eclipse.org/legal/epl-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0
 *
 * Contributors:
 *   Michael Oberlehner - initial API and implementation and/or initial documentation
 *******************************************************************************/
package org.eclipse.fordiac.ide.library.uao.ui.wizards;

import java.lang.reflect.InvocationTargetException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.text.MessageFormat;
import java.util.concurrent.atomic.AtomicBoolean;

import org.eclipse.core.resources.IProject;
import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.fordiac.ide.library.uao.UaoEmfManifestLoader;
import org.eclipse.fordiac.ide.library.uao.UaoLibraryImporter;
import org.eclipse.fordiac.ide.library.uao.model.mgmt.ManifestType;
import org.eclipse.fordiac.ide.library.uao.ui.Messages;
import org.eclipse.jface.dialogs.IMessageProvider;
import org.eclipse.jface.wizard.WizardPage;
import org.eclipse.swt.SWT;
import org.eclipse.swt.events.ModifyEvent;
import org.eclipse.swt.events.ModifyListener;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.DirectoryDialog;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.Text;

public class UAOLibraryImportWizardPage extends WizardPage {

	private final IProject selectedProject;

	private Text folderText;
	private Label info;
	private Path selectedFolder;

	protected UAOLibraryImportWizardPage(final String pageName, final IProject selectedProject) {
		super(pageName);
		this.selectedProject = selectedProject;
		setTitle(Messages.UAOLibraryImportWizard_Title);
		setDescription(Messages.UAOLibraryImportWizard_Description);
		if (selectedProject == null) {
			setMessage(Messages.UAOLibraryImportWizardPage_NoTargetProject, IMessageProvider.WARNING);
		}
	}

	@Override
	public void createControl(final Composite parent) {
		final Composite container = new Composite(parent, SWT.NONE);
		container.setLayout(new GridLayout(3, false));
		container.setLayoutData(new GridData(SWT.FILL, SWT.TOP, true, false));

		new Label(container, SWT.NONE).setText(Messages.UAOLibraryImportWizardPage_ModuleFolder);

		folderText = new Text(container, SWT.BORDER);
		folderText.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));

		final Button browse = new Button(container, SWT.PUSH);
		browse.setText(Messages.UAOLibraryImportWizardPage_Browse);

		info = new Label(container, SWT.WRAP);
		final GridData infoGd = new GridData(SWT.FILL, SWT.TOP, true, false);
		infoGd.horizontalSpan = 3;
		info.setLayoutData(infoGd);
		info.setText(Messages.UAOLibraryImportWizardPage_NoFolderSelected);

		final ModifyListener ml = (final ModifyEvent e) -> validate();
		folderText.addModifyListener(ml);

		browse.addListener(SWT.Selection, ev -> {
			final DirectoryDialog dd = new DirectoryDialog(getShell());
			dd.setText(Messages.UAOLibraryImportWizardPage_SelectModuleFolder);
			final String chosen = dd.open();
			if (chosen != null && !chosen.isBlank()) {
				folderText.setText(chosen);
			}
		});

		setControl(container);
		setPageComplete(false);
	}

	public boolean convertAndImport() {
		validate();
		if (!isPageComplete()) {
			return false;
		}

		final Path folder = selectedFolder;
		final AtomicBoolean imported = new AtomicBoolean();
		try {
			getContainer().run(true, false, monitor -> {
				monitor.beginTask(Messages.UAOLibraryImportWizardPage_LibraryImport, IProgressMonitor.UNKNOWN);
				try {
					imported.set(UaoLibraryImporter.convertAndInstall(folder, selectedProject, true, true) != null);
				} finally {
					monitor.done();
				}
			});
		} catch (final InvocationTargetException e) {
			final Throwable cause = e.getTargetException();
			setErrorMessage(cause.getLocalizedMessage() != null ? cause.getLocalizedMessage() : cause.toString());
			return false;
		} catch (final InterruptedException e) {
			Thread.currentThread().interrupt();
			setErrorMessage(Messages.UAOLibraryImportWizardPage_OperationCancelled);
			return false;
		}
		if (!imported.get()) {
			setErrorMessage(Messages.UAOLibraryImportWizard_ImportFailed);
		}
		return imported.get();
	}

	private void validate() {
		final String text = folderText.getText();
		try {
			selectedFolder = text.isBlank() ? null : Path.of(text);
		} catch (final InvalidPathException e) {
			selectedFolder = null;
		}
		setPageComplete(isComplete());
	}

	private boolean isComplete() {
		if (selectedFolder == null || !Files.isDirectory(selectedFolder)) {
			setErrorMessage(Messages.UAOLibraryImportWizardPage_SelectExistingFolder);
			info.setText(Messages.UAOLibraryImportWizardPage_NoFolderSelected);
			return false;
		}

		final ManifestType mt = UaoEmfManifestLoader.loadManifestType(selectedFolder).orElse(null);
		if (mt == null || mt.getLibrary() == null) {
			setErrorMessage(Messages.UAOLibraryImportWizardPage_ManifestNotLoaded);
			info.setText(Messages.UAOLibraryImportWizardPage_ManifestExpected);
			return false;
		}

		setErrorMessage(null);
		info.setText(MessageFormat.format(Messages.UAOLibraryImportWizardPage_ManifestLoaded,
				mt.getLibrary().getName(), mt.getLibrary().getVersion()));
		return true;
	}
}
