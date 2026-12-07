/*******************************************************************************
 * Copyright (c) 2024 Primetals Technologies Austria GmbH
 *
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * http://www.eclipse.org/legal/epl-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0
 *
 * Contributors:
 *   Alois Zoitl - Extracted from ConfigureableMoveFBSection
 *******************************************************************************/
package org.eclipse.fordiac.ide.application.properties.memberaccess;

import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;

import org.eclipse.emf.common.util.EList;
import org.eclipse.fordiac.ide.model.commands.change.ChangePinVisibilityCommand;
import org.eclipse.fordiac.ide.model.libraryElement.BlockFBNetworkElement;
import org.eclipse.fordiac.ide.model.libraryElement.IInterfaceElement;
import org.eclipse.fordiac.ide.model.libraryElement.VarDeclaration;
import org.eclipse.fordiac.ide.ui.FordiacMessages;
import org.eclipse.fordiac.ide.ui.widget.CommandExecutor;
import org.eclipse.gef.commands.Command;
import org.eclipse.gef.commands.CompoundCommand;
import org.eclipse.jface.layout.GridDataFactory;
import org.eclipse.jface.layout.GridLayoutFactory;
import org.eclipse.jface.layout.TreeColumnLayout;
import org.eclipse.jface.viewers.CheckboxTreeViewer;
import org.eclipse.jface.viewers.ColumnWeightData;
import org.eclipse.jface.viewers.ICheckStateListener;
import org.eclipse.jface.viewers.ICheckStateProvider;
import org.eclipse.jface.viewers.TreeViewer;
import org.eclipse.jface.viewers.TreeViewerColumn;
import org.eclipse.swt.SWT;
import org.eclipse.swt.custom.ScrolledComposite;
import org.eclipse.swt.events.MouseEvent;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.Group;
import org.eclipse.swt.widgets.ScrollBar;
import org.eclipse.swt.widgets.Scrollable;
import org.eclipse.ui.views.properties.tabbed.TabbedPropertySheetWidgetFactory;

public class MemberAccessViewer {

	private final boolean input;
	private final CommandExecutor cmdExecutor;
	private TreeViewer viewer;
	private BlockFBNetworkElement block;

	public MemberAccessViewer(final boolean input, final CommandExecutor cmdExecutor) {
		this.input = input;
		Objects.nonNull(cmdExecutor);
		this.cmdExecutor = cmdExecutor;
	}

	public void createControls(final Composite parent, final TabbedPropertySheetWidgetFactory widgetFactory) {
		final Group group = widgetFactory.createGroup(parent,
				(input) ? FordiacMessages.Inputs : FordiacMessages.Outputs);
		GridLayoutFactory.fillDefaults().applyTo(group);
		GridDataFactory.fillDefaults().align(SWT.FILL, SWT.FILL).grab(true, true).applyTo(group);

		// Wrapper composite to hold the table. This is needed especially for windows
		// that the table is not drawn on top of the group's headline
		final Composite wrapper = widgetFactory.createComposite(group);
		GridLayoutFactory.fillDefaults().applyTo(wrapper);
		GridDataFactory.fillDefaults().align(SWT.FILL, SWT.FILL).grab(true, true).applyTo(wrapper);

		viewer = createMemberAccessViewer(wrapper);
	}

	public void setInput(final BlockFBNetworkElement block) {
		this.block = block;

		if (block == null) {
			viewer.setInput(null);
		} else if (!(viewer.getInput() instanceof final MemberAccessTree memAccessTree)
				|| memAccessTree.getBlockFBNetworkElement() != block) {
			final EList<VarDeclaration> variables = (input) ? block.getInterface().getInputVars()
					: block.getInterface().getOutputVars();
			viewer.setInput(new MemberAccessTree(block, variables));
			updateVisibility();
		}
	}

	public void updateVisibility() {
		if (block != null) {
			updateVisibility(block.getInterface().getAllInterfaceElements()
					.filter(ie -> ie instanceof final VarDeclaration vardecl && ie.isIsInput() == input
							&& !vardecl.isInOutVar()));
		}
	}

	private void updateVisibility(final Stream<IInterfaceElement> vars) {
		final MemberAccessTree memAccessTree = (MemberAccessTree) viewer.getInput();
		vars.forEach(ie -> {
			final MemberAccessTreeNode node = memAccessTree.getChild(ie.getRelativeName(block));
			if (node != null && node.isVisible() != ie.isVisible()) {
				node.setVisible(ie.isVisible());
				viewer.update(node, null);
			}
		});
	}

	private TreeViewer createMemberAccessViewer(final Composite parent) {
		final CheckboxTreeViewer newViewer = new CheckboxTreeViewer(parent, SWT.MULTI);
		newViewer.setUseHashlookup(true);
		newViewer.setAutoExpandLevel(2);
		configureTreeLayout(parent, newViewer);
		newViewer.setContentProvider(new MemberAccessContentProvider());
		newViewer.setLabelProvider(new MemberAccessLabelProvider());
		newViewer.setCheckStateProvider(new ICheckStateProvider() {
			@Override
			public boolean isChecked(final Object element) {
				if (element instanceof final MemberAccessTreeNode memAccessTreeNode) {
					return memAccessTreeNode.isVisible();
				}
				return false;
			}

			@Override
			public boolean isGrayed(final Object element) {
				return false;
			}
		});
		newViewer.addCheckStateListener(getCheckStateListener());
		attachKeyListener(newViewer);
		hookScrollForwarding(newViewer);
		return newViewer;
	}

	private static void configureTreeLayout(final Composite parent, final TreeViewer viewer) {
		final TreeColumnLayout layout = new TreeColumnLayout();
		parent.setLayout(layout);

		final TreeViewerColumn variableName = new TreeViewerColumn(viewer, SWT.LEFT);
		final TreeViewerColumn variableType = new TreeViewerColumn(viewer, SWT.LEFT);
		final TreeViewerColumn comment = new TreeViewerColumn(viewer, SWT.LEFT);

		viewer.getTree().setHeaderVisible(true);
		variableName.getColumn().setResizable(true);
		variableType.getColumn().setResizable(true);

		variableName.getColumn().setText(FordiacMessages.Name);
		variableType.getColumn().setText(FordiacMessages.Type);
		comment.getColumn().setText(FordiacMessages.Comment);

		layout.setColumnData(variableName.getColumn(), new ColumnWeightData(30, true));
		layout.setColumnData(variableType.getColumn(), new ColumnWeightData(20, true));
		layout.setColumnData(comment.getColumn(), new ColumnWeightData(50, true));
	}

	private ICheckStateListener getCheckStateListener() {
		return event -> {
			final MemberAccessTreeNode node = (MemberAccessTreeNode) event.getElement();
			final Command cmd = createPinVisibilityCommand(node.getNamePath(), event.getChecked());
			if (cmd != null && cmd.canExecute()) {
				cmdExecutor.executeCommand(cmd);
			} else {
				// reset checkmark as command was not executed
				((TreeViewer) event.getSource()).update(node, null);
			}
		};
	}

	private void attachKeyListener(final CheckboxTreeViewer newViewer) {
		newViewer.getTree().addListener(SWT.KeyDown, e -> {
			if (e.character != ' ' || e.stateMask != 0) {
				return;
			}
			final CompoundCommand cpCmd = new CompoundCommand();
			viewer.getStructuredSelection().stream() //
					.filter(MemberAccessTreeNode.class::isInstance).map(MemberAccessTreeNode.class::cast)
					.forEach(node -> {
						final Command cmd = createPinVisibilityCommand(node.getNamePath(), !node.isVisible());
						if (cmd != null && cmd.canExecute()) {
							cpCmd.add(cmd);
						}
					});

			if (!cpCmd.isEmpty()) {
				cmdExecutor.executeCommand(cpCmd);
			}

			e.doit = false; // stop the native toggle from flipping the focused row a second time
		});
	}

	private Command createPinVisibilityCommand(final List<String> path, final boolean visible) {
		final IInterfaceElement ie = block.getInterface().getInterfaceElement(path, visible);
		if (ie == null) {
			return null;
		}
		final ChangePinVisibilityCommand cmd = new ChangePinVisibilityCommand(ie, visible);
		if (!block.isMapped()) {
			return cmd;
		}

		final IInterfaceElement mappedIE = block.getOpposite().getInterface().getInterfaceElement(path, visible);
		if (mappedIE == null) {
			return cmd;
		}
		return cmd.chain(new ChangePinVisibilityCommand(mappedIE, visible));
	}

	private static void hookScrollForwarding(final CheckboxTreeViewer viewer) {
		if (!(viewer.getControl() instanceof final Scrollable scrollable)) {
			return;
		}

		final ScrollBar vBar = scrollable.getVerticalBar();
		if (vBar == null) {
			return;
		}

		scrollable.addMouseWheelListener(event -> {
			final boolean atTop = vBar.getSelection() <= 0;
			final boolean atBottom = vBar.getSelection() >= (vBar.getMaximum() - vBar.getThumb());
			final boolean scrollingUp = event.count > 0;
			final boolean scrollingDown = event.count < 0;

			if ((scrollingUp && atTop) || (scrollingDown && atBottom)) {
				forwardScrollEvent(scrollable, event);
			}
		});
	}

	private static void forwardScrollEvent(final Scrollable scrollable, final MouseEvent event) {
		Composite p = scrollable.getParent();
		while (p != null) {
			if (p instanceof final ScrolledComposite sc) {
				final ScrollBar parentVBar = sc.getVerticalBar();
				if (parentVBar != null && parentVBar.isVisible()) {
					parentVBar.setSelection(parentVBar.getSelection() + parentVBar.getIncrement() * -event.count);
					final Event fwd = new Event();
					fwd.widget = parentVBar;
					fwd.detail = SWT.NONE;
					parentVBar.notifyListeners(SWT.Selection, fwd);
				}
				break;
			}
			p = p.getParent();
		}
	}

}
