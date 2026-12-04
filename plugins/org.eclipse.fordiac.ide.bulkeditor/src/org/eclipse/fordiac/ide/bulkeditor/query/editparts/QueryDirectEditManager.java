/*******************************************************************************
 * Copyright (c) 2026 Primetals Technologies Austria GmbH, Osoft e.U.
 *
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * http://www.eclipse.org/legal/epl-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0
 *
 * Contributors:
 *   Sebastian Hollersbacher - initial API and implementation and/or initial documentation
 *   Michael Oberlehner - add content assist to query nodes
 *******************************************************************************/
package org.eclipse.fordiac.ide.bulkeditor.query.editparts;

import org.eclipse.fordiac.ide.bulkeditor.query.QueryModelHelper;
import org.eclipse.fordiac.ide.bulkeditor.query.figures.QueryNodeFigure.EditableValue;
import org.eclipse.fordiac.ide.bulkeditor.query.model.FieldConstraint;
import org.eclipse.fordiac.ide.gef.editparts.LabelDirectEditManager;
import org.eclipse.fordiac.ide.ui.widget.nattable.NatTableWidgetFactory;
import org.eclipse.gef.GraphicalEditPart;
import org.eclipse.jface.bindings.keys.KeyStroke;
import org.eclipse.jface.fieldassist.ContentProposalAdapter;
import org.eclipse.jface.fieldassist.IContentProposalProvider;
import org.eclipse.jface.fieldassist.TextContentAdapter;
import org.eclipse.jface.viewers.CellEditor;
import org.eclipse.jface.viewers.TextCellEditor;
import org.eclipse.swt.SWT;
import org.eclipse.swt.events.KeyEvent;
import org.eclipse.swt.widgets.Composite;

/** Edits a value shown in a label of a query node. */
public class QueryDirectEditManager extends LabelDirectEditManager {

	private final EditableValue editableValue;
	private final IContentProposalProvider proposalProvider;

	public QueryDirectEditManager(final GraphicalEditPart source, final EditableValue editableValue,
			final IContentProposalProvider proposalProvider) {
		super(source, editableValue.label());
		this.editableValue = editableValue;
		this.proposalProvider = proposalProvider;
	}

	@Override
	protected Object getDirectEditFeature() {
		return editableValue;
	}

	@Override
	protected CellEditor createCellEditorOn(final Composite composite) {
		if (proposalProvider != null) {
			return new ProposalTextCellEditor(composite, proposalProvider);
		}
		return super.createCellEditorOn(composite);
	}

	public static boolean hasAcceptedDeclaration(final CellEditor cellEditor) {
		return cellEditor instanceof final ProposalTextCellEditor editor && editor.acceptedDeclaration;
	}

	private class ProposalTextCellEditor extends TextCellEditor {
		private final ContentProposalAdapter proposalAdapter;
		private boolean acceptedDeclaration;

		public ProposalTextCellEditor(final Composite parent, final IContentProposalProvider proposalProvider) {
			super(parent);
			proposalAdapter = new ContentProposalAdapter(text, new TextContentAdapter(), proposalProvider,
					KeyStroke.getInstance(SWT.CTRL, SWT.SPACE), NatTableWidgetFactory.getActivationChars());
			proposalAdapter.setProposalAcceptanceStyle(ContentProposalAdapter.PROPOSAL_REPLACE);
			if (editableValue.element() instanceof final FieldConstraint field
					&& QueryModelHelper.isAttributeNameField(field)) {
				text.addModifyListener(_ -> acceptedDeclaration = false);
				proposalAdapter.addContentProposalListener(_ -> {
					acceptedDeclaration = true;
					setDirty(true);
				});
			}
		}

		@Override
		protected void keyReleaseOccured(final KeyEvent keyEvent) {
			// while the proposals are shown the keys belong to the proposal popup
			if (!proposalAdapter.isProposalPopupOpen()) {
				super.keyReleaseOccured(keyEvent);
			}
		}

		@Override
		protected void focusLost() {
			if (!proposalAdapter.isProposalPopupOpen()) {
				super.focusLost();
			}
		}

		@Override
		protected boolean dependsOnExternalFocusListener() {
			return false;
		}
	}
}
