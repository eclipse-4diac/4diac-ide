/*******************************************************************************
 * Copyright (c) 2026 Dev
 *
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * http://www.eclipse.org/legal/epl-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0
 *
 * Contributors:
 *   Dev - initial implementation
 *******************************************************************************/
package org.eclipse.fordiac.ide.library.ui.preferences;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

import org.eclipse.core.runtime.ILog;
import org.eclipse.fordiac.ide.library.preferences.HttpLibrarySource;
import org.eclipse.fordiac.ide.library.preferences.HttpLibrarySourceStore;
import org.eclipse.fordiac.ide.library.ui.Messages;
import org.eclipse.jface.dialogs.TitleAreaDialog;
import org.eclipse.jface.preference.PreferencePage;
import org.eclipse.jface.viewers.ArrayContentProvider;
import org.eclipse.jface.viewers.ColumnLabelProvider;
import org.eclipse.jface.viewers.TableViewer;
import org.eclipse.jface.viewers.TableViewerColumn;
import org.eclipse.jface.window.Window;
import org.eclipse.swt.SWT;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.swt.widgets.Text;
import org.eclipse.ui.IWorkbench;
import org.eclipse.ui.IWorkbenchPreferencePage;

public final class HttpLibrarySourcesPreferencePage extends PreferencePage implements IWorkbenchPreferencePage {

	private final List<HttpLibrarySource> sources = new ArrayList<>();
	private HttpLibrarySourceStore store;
	private TableViewer viewer;
	private boolean loadFailed;

	public HttpLibrarySourcesPreferencePage() {
		setTitle(Messages.HttpLibrarySources_Title);
		setDescription(Messages.HttpLibrarySources_Description);
		noDefaultButton();
	}

	@Override
	public void init(final IWorkbench workbench) {
		// The configuration belongs to the workspace, not a workbench window.
	}

	@Override
	protected Control createContents(final Composite parent) {
		final Composite root = new Composite(parent, SWT.NONE);
		root.setLayout(new GridLayout(2, false));
		viewer = new TableViewer(root, SWT.BORDER | SWT.FULL_SELECTION | SWT.SINGLE);
		viewer.setContentProvider(ArrayContentProvider.getInstance());
		viewer.getTable().setHeaderVisible(true);
		viewer.getTable().setLinesVisible(true);
		viewer.getTable().setLayoutData(new GridData(SWT.FILL, SWT.FILL, true, true));
		column(Messages.HttpLibrarySources_Name, 160, HttpLibrarySource::name);
		column(Messages.HttpLibrarySources_Url, 340, HttpLibrarySource::url);
		final Composite buttons = new Composite(root, SWT.NONE);
		buttons.setLayout(new GridLayout());
		buttons.setLayoutData(new GridData(SWT.FILL, SWT.TOP, false, false));
		button(buttons, Messages.HttpLibrarySources_Add, () -> edit(null));
		final Button edit = button(buttons, Messages.HttpLibrarySources_Edit, () -> edit(selected()));
		final Button remove = button(buttons, Messages.HttpLibrarySources_Remove, () -> {
			sources.remove(selected());
			viewer.refresh();
		});
		edit.setEnabled(false);
		remove.setEnabled(false);
		viewer.addSelectionChangedListener(_ -> {
			edit.setEnabled(selected() != null);
			remove.setEnabled(selected() != null);
		});
		viewer.addDoubleClickListener(_ -> edit(selected()));
		try {
			store = HttpLibrarySourceStore.getDefault();
			sources.addAll(store.load());
		} catch (final IOException e) {
			loadFailed = true;
			setErrorMessage(e.getMessage());
			ILog.get().error(e.getMessage(), e);
		}
		viewer.setInput(sources);
		root.setEnabled(!loadFailed);
		return root;
	}

	private void column(final String title, final int width, final Function<HttpLibrarySource, String> value) {
		final TableViewerColumn column = new TableViewerColumn(viewer, SWT.NONE);
		column.getColumn().setText(title);
		column.getColumn().setWidth(width);
		column.setLabelProvider(new ColumnLabelProvider() {
			@Override
			public String getText(final Object element) {
				return value.apply((HttpLibrarySource) element);
			}
		});
	}

	private static Button button(final Composite parent, final String label, final Runnable action) {
		final Button button = new Button(parent, SWT.PUSH);
		button.setText(label);
		button.setLayoutData(new GridData(SWT.FILL, SWT.TOP, true, false));
		button.addListener(SWT.Selection, _ -> action.run());
		return button;
	}

	private HttpLibrarySource selected() {
		return (HttpLibrarySource) viewer.getStructuredSelection().getFirstElement();
	}

	private void edit(final HttpLibrarySource previous) {
		if (loadFailed) {
			return;
		}
		final SourceDialog dialog = new SourceDialog(getShell(), previous);
		if (dialog.open() == Window.OK) {
			if (previous == null) {
				sources.add(dialog.result);
			} else {
				sources.set(sources.indexOf(previous), dialog.result);
			}
			viewer.refresh();
		}
	}

	@Override
	public boolean performOk() {
		if (loadFailed) {
			return true;
		}
		try {
			store.save(sources);
			setErrorMessage(null);
			return true;
		} catch (final IOException e) {
			setErrorMessage(e.getMessage());
			ILog.get().error(e.getMessage(), e);
			return false;
		}
	}

	@Override
	protected void performApply() {
		performOk();
	}

	private final class SourceDialog extends TitleAreaDialog {
		private final HttpLibrarySource previous;
		private Text name;
		private Text url;
		private Button authenticated;
		private Text username;
		private Text password;
		private HttpLibrarySource result;

		SourceDialog(final Shell parent, final HttpLibrarySource previous) {
			super(parent);
			this.previous = previous;
		}

		@Override
		protected Control createDialogArea(final Composite parent) {
			final Composite area = (Composite) super.createDialogArea(parent);
			setTitle(Messages.HttpLibrarySources_SourceTitle);
			setMessage(Messages.HttpLibrarySources_SourceDescription);
			final Composite fields = new Composite(area, SWT.NONE);
			fields.setLayout(new GridLayout(2, false));
			fields.setLayoutData(new GridData(SWT.FILL, SWT.FILL, true, true));
			name = field(fields, Messages.HttpLibrarySources_Name, previous == null ? "" : previous.name(), SWT.NONE); //$NON-NLS-1$
			url = field(fields, Messages.HttpLibrarySources_Url, previous == null ? "" : previous.url(), SWT.NONE); //$NON-NLS-1$
			authenticated = new Button(fields, SWT.CHECK);
			authenticated.setText(Messages.HttpLibrarySources_Basic);
			authenticated.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false, 2, 1));
			authenticated.setSelection(previous != null && previous.authenticated());
			username = field(fields, Messages.HttpLibrarySources_Username, previous == null ? "" : previous.username(), //$NON-NLS-1$
					SWT.NONE);
			password = field(fields, Messages.HttpLibrarySources_Password, previous == null ? "" : previous.password(), //$NON-NLS-1$
					SWT.PASSWORD);
			authenticated.addListener(SWT.Selection, _ -> updateAuthentication());
			updateAuthentication();
			return area;
		}

		private static Text field(final Composite parent, final String label, final String value, final int style) {
			new Label(parent, SWT.NONE).setText(label);
			final Text text = new Text(parent, SWT.BORDER | style);
			final GridData data = new GridData(SWT.FILL, SWT.CENTER, true, false);
			data.widthHint = 360;
			text.setLayoutData(data);
			text.setText(value);
			return text;
		}

		private void updateAuthentication() {
			username.setEnabled(authenticated.getSelection());
			password.setEnabled(authenticated.getSelection());
		}

		@Override
		protected void okPressed() {
			try {
				result = new HttpLibrarySource(name.getText(), url.getText(), authenticated.getSelection(),
						username.getText(), password.getText());
				if (sources.stream().anyMatch(source -> source != previous && source.name().equals(result.name()))) {
					setErrorMessage(org.eclipse.fordiac.ide.library.Messages.HttpLibrarySource_DuplicateName);
					return;
				}
				super.okPressed();
			} catch (final IllegalArgumentException e) {
				setErrorMessage(e.getMessage());
			}
		}
	}
}
