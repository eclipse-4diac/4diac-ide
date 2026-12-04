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

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;

import org.eclipse.core.resources.IProject;
import org.eclipse.draw2d.ChopboxAnchor;
import org.eclipse.draw2d.ConnectionAnchor;
import org.eclipse.draw2d.IFigure;
import org.eclipse.draw2d.geometry.Insets;
import org.eclipse.emf.ecore.EClass;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EStructuralFeature;
import org.eclipse.fordiac.ide.bulkeditor.commands.ChangeQueryFeatureCommand;
import org.eclipse.fordiac.ide.bulkeditor.query.QueryModelHelper;
import org.eclipse.fordiac.ide.bulkeditor.query.figures.QueryAttributeDeclarationNodeFigure;
import org.eclipse.fordiac.ide.bulkeditor.query.figures.QueryConstraintNodeFigure;
import org.eclipse.fordiac.ide.bulkeditor.query.figures.QueryNodeFigure;
import org.eclipse.fordiac.ide.bulkeditor.query.figures.QueryNodeFigure.EditableValue;
import org.eclipse.fordiac.ide.bulkeditor.query.figures.QueryPlaceholderNodeFigure;
import org.eclipse.fordiac.ide.bulkeditor.query.model.AllInstances;
import org.eclipse.fordiac.ide.bulkeditor.query.model.AttributeDeclaration;
import org.eclipse.fordiac.ide.bulkeditor.query.model.BasicFB;
import org.eclipse.fordiac.ide.bulkeditor.query.model.CompositeFB;
import org.eclipse.fordiac.ide.bulkeditor.query.model.Connection;
import org.eclipse.fordiac.ide.bulkeditor.query.model.Constraint;
import org.eclipse.fordiac.ide.bulkeditor.query.model.FieldConstraint;
import org.eclipse.fordiac.ide.bulkeditor.query.model.FunctionFB;
import org.eclipse.fordiac.ide.bulkeditor.query.model.Placeholder;
import org.eclipse.fordiac.ide.bulkeditor.query.model.PropertyConstraint;
import org.eclipse.fordiac.ide.bulkeditor.query.model.QueryPackage;
import org.eclipse.fordiac.ide.bulkeditor.query.model.ServiceInterfaceFB;
import org.eclipse.fordiac.ide.bulkeditor.query.model.SimpleFB;
import org.eclipse.fordiac.ide.bulkeditor.query.model.TypedSubapp;
import org.eclipse.fordiac.ide.bulkeditor.query.policies.DeleteQueryNodeEditPolicy;
import org.eclipse.fordiac.ide.bulkeditor.query.policies.QueryDirectEditPolicy;
import org.eclipse.fordiac.ide.bulkeditor.search.QuerySearchAdapter;
import org.eclipse.fordiac.ide.gef.policies.ModifiedMoveHandle;
import org.eclipse.fordiac.ide.gef.preferences.GefPreferenceConstants;
import org.eclipse.fordiac.ide.model.libraryElement.LibraryElement;
import org.eclipse.fordiac.ide.model.libraryElement.LibraryElementPackage;
import org.eclipse.fordiac.ide.model.typelibrary.TypeEntry;
import org.eclipse.fordiac.ide.model.typelibrary.TypeLibrary;
import org.eclipse.fordiac.ide.model.typelibrary.TypeLibraryManager;
import org.eclipse.fordiac.ide.model.ui.widgets.AdapterTypeSelectionContentProvider;
import org.eclipse.fordiac.ide.model.ui.widgets.AttributeSelectionContentProvider;
import org.eclipse.fordiac.ide.model.ui.widgets.DataTypeSelectionContentProvider;
import org.eclipse.fordiac.ide.model.ui.widgets.EventTypeSelectionContentProvider;
import org.eclipse.fordiac.ide.model.ui.widgets.FBTypeSelectionContentProvider;
import org.eclipse.fordiac.ide.model.ui.widgets.ITypeSelectionContentProvider;
import org.eclipse.fordiac.ide.model.ui.widgets.TypeSelectionProposalProvider;
import org.eclipse.gef.ConnectionEditPart;
import org.eclipse.gef.DragTracker;
import org.eclipse.gef.EditPolicy;
import org.eclipse.gef.Handle;
import org.eclipse.gef.NodeEditPart;
import org.eclipse.gef.Request;
import org.eclipse.gef.RequestConstants;
import org.eclipse.gef.editparts.AbstractGraphicalEditPart;
import org.eclipse.gef.editpolicies.NonResizableEditPolicy;
import org.eclipse.gef.requests.DirectEditRequest;
import org.eclipse.gef.requests.LocationRequest;
import org.eclipse.gef.tools.SelectEditPartTracker;
import org.eclipse.jface.fieldassist.ContentProposal;
import org.eclipse.jface.fieldassist.IContentProposalProvider;
import org.eclipse.swt.SWT;

/** Edit part of a query element shown as node of the query viewer. */
public class QueryNodeEditPart extends AbstractGraphicalEditPart implements NodeEditPart {

	/** Connections are matched by the type of their source pin: a data, event or adapter type. */
	private static final ITypeSelectionContentProvider CONNECTION_TYPES = new ITypeSelectionContentProvider() {
		@Override
		public Stream<LibraryElement> getTypes(final Object input) {
			return Stream.concat(DataTypeSelectionContentProvider.INSTANCE.getTypes(input),
					EventTypeSelectionContentProvider.INSTANCE.getTypes(input));
		}

		@Override
		public Stream<TypeEntry> getTypeEntries(final Object input) {
			return Stream.concat(DataTypeSelectionContentProvider.INSTANCE.getTypeEntries(input),
					AdapterTypeSelectionContentProvider.INSTANCE.getTypeEntries(input));
		}
	};

	private final IProject project;
	private ConnectionAnchor anchor;

	public QueryNodeEditPart(final IProject project) {
		this.project = project;
	}

	@Override
	public EObject getModel() {
		return (EObject) super.getModel();
	}

	@Override
	public QueryNodeFigure getFigure() {
		return (QueryNodeFigure) super.getFigure();
	}

	@Override
	protected IFigure createFigure() {
		final QueryNodeFigure figure = createNodeFigure();
		figure.setFeatureChangeHandler(this::changeFeature);
		return figure;
	}

	protected QueryNodeFigure createNodeFigure() {
		return switch (getModel()) {
		case final Constraint constraint -> new QueryConstraintNodeFigure(constraint, this::isFieldEditable);
		case final Placeholder placeholder -> new QueryPlaceholderNodeFigure(placeholder);
		case final AttributeDeclaration declaration -> new QueryAttributeDeclarationNodeFigure(declaration);
		case final EObject element -> new QueryNodeFigure(element);
		};
	}

	private boolean isFieldEditable(final FieldConstraint field) {
		if (!(field.eContainer() instanceof final PropertyConstraint constraint) || constraint.getType() != field) {
			return true;
		}
		return QueryModelHelper.getExactAttributeDeclaration(constraint, getTypeLibrary(),
				QuerySearchAdapter.resolvePlaceholders(getDiagram().getQuery())) == null;
	}

	@Override
	protected void createEditPolicies() {
		final NonResizableEditPolicy selectionPolicy = new NonResizableEditPolicy() {
			@Override
			protected List<Handle> createSelectionHandles() {
				final List<Handle> list = new ArrayList<>(1);
				list.add(new ModifiedMoveHandle(getHost(), new Insets(2), GefPreferenceConstants.CORNER_DIM));
				return list;
			}
		};
		selectionPolicy.setDragAllowed(false);
		installEditPolicy(EditPolicy.SELECTION_FEEDBACK_ROLE, selectionPolicy);
		installEditPolicy(EditPolicy.COMPONENT_ROLE, new DeleteQueryNodeEditPolicy());
		installEditPolicy(EditPolicy.DIRECT_EDIT_ROLE, new QueryDirectEditPolicy());
	}

	@Override
	protected void refreshVisuals() {
		getFigure().setCollapsed(
				getDiagram().isCollapsed(getModel()) && QueryModelHelper.hasCollapsibleChildren(getModel()));
		getFigure().refresh();
	}

	@Override
	public DragTracker getDragTracker(final Request request) {
		// the nodes are placed by the query layout and can only be selected
		return new SelectEditPartTracker(this) {
			@Override
			protected boolean handleButtonUp(final int button) {
				if (button == 1 && isInState(STATE_DRAG) && isPlainClick()
						&& getFigure().getEditableValueAt(getLocation()) != null) {
					// values are edited with a single click, like the toggle buttons are pressed
					performSelection();
					final DirectEditRequest directEditRequest = new DirectEditRequest();
					directEditRequest.setLocation(getLocation());
					performRequest(directEditRequest);
					setState(STATE_TERMINAL);
					return true;
				}
				return super.handleButtonUp(button);
			}

			private boolean isPlainClick() {
				return !getCurrentInput().isModKeyDown(SWT.MOD1) && !getCurrentInput().isShiftKeyDown();
			}
		};
	}

	@Override
	public void performRequest(final Request request) {
		final EditableValue editableValue = getEditableValue(request);
		if (editableValue != null) {
			new QueryDirectEditManager(this, editableValue, getProposalProvider(editableValue.element())).show();
		} else if (RequestConstants.REQ_OPEN.equals(request.getType())) {
			toggleCollapsed();
		} else {
			super.performRequest(request);
		}
	}

	@Override
	protected List<QueryConnection> getModelSourceConnections() {
		// placeholders are shown in rows above the query without connections
		return getDiagram().getVisibleChildren(getModel()).stream().filter(child -> !(child instanceof Placeholder))
				.map(child -> new QueryConnection(getModel(), child)).toList();
	}

	@Override
	protected List<QueryConnection> getModelTargetConnections() {
		final EObject container = getModel().eContainer();
		if (container == null || getModel() instanceof Placeholder) {
			return List.of();
		}
		return List.of(new QueryConnection(container, getModel()));
	}

	@Override
	public ConnectionAnchor getSourceConnectionAnchor(final ConnectionEditPart connection) {
		return getAnchor();
	}

	@Override
	public ConnectionAnchor getTargetConnectionAnchor(final ConnectionEditPart connection) {
		return getAnchor();
	}

	@Override
	public ConnectionAnchor getSourceConnectionAnchor(final Request request) {
		return getAnchor();
	}

	@Override
	public ConnectionAnchor getTargetConnectionAnchor(final Request request) {
		return getAnchor();
	}

	protected IProject getProject() {
		return project;
	}

	protected TypeLibrary getTypeLibrary() {
		return TypeLibraryManager.INSTANCE.getTypeLibrary(project);
	}

	protected void changeFeature(final EObject element, final EStructuralFeature feature, final Object value) {
		if (!Objects.equals(element.eGet(feature), value)) {
			getViewer().getEditDomain().getCommandStack()
					.execute(new ChangeQueryFeatureCommand(element, feature, value));
		}
	}

	private ConnectionAnchor getAnchor() {
		if (anchor == null) {
			anchor = new ChopboxAnchor(getFigure());
		}
		return anchor;
	}

	private QueryDiagram getDiagram() {
		return (QueryDiagram) getParent().getModel();
	}

	private EditableValue getEditableValue(final Request request) {
		if ((RequestConstants.REQ_OPEN.equals(request.getType())
				|| RequestConstants.REQ_DIRECT_EDIT.equals(request.getType()))
				&& request instanceof final LocationRequest locationRequest) {
			return getFigure().getEditableValueAt(locationRequest.getLocation());
		}
		return null;
	}

	private IContentProposalProvider getProposalProvider(final EObject element) {
		if (element instanceof AttributeDeclaration
				|| element instanceof final FieldConstraint field && QueryModelHelper.isAttributeNameField(field)) {
			return new TypeSelectionProposalProvider(this::getTypeLibrary, AttributeSelectionContentProvider.INSTANCE) {
				@Override
				public ContentProposal[] getProposals(final String contents, final int position) {
					return getContentProvider().getTypeEntries(getTypeLibrary())
							.filter(entry -> matches(entry.getTypeName(), contents)
									|| matches(entry.getFullTypeName(), contents))
							.map(this::createProposal)
							.sorted((left, right) -> left.getLabel().compareTo(right.getLabel()))
							.toArray(ContentProposal[]::new);
				}
			};
		}
		if (element instanceof final FieldConstraint field
				&& field.eContainmentFeature() == QueryPackage.Literals.PROPERTY_CONSTRAINT__TYPE) {
			final ITypeSelectionContentProvider types = getTypeContentProvider(field);
			if (types == null) {
				return null;
			}
			return new TypeSelectionProposalProvider(this::getTypeLibrary, types) {
				@Override
				protected ContentProposal createProposal(final TypeEntry entry) {
					// Query filters compare the simple type name, even for types in a package.
					return new ContentProposal(entry.getTypeName(), entry.getTypeName(), entry.getFullTypeName());
				}
			};
		}
		return null;
	}

	private static ITypeSelectionContentProvider getTypeContentProvider(final FieldConstraint field) {
		return switch (QueryModelHelper.getConstrainedNetworkElement(field)) {
		case null -> DataTypeSelectionContentProvider.INSTANCE;
		case final Connection _ -> CONNECTION_TYPES;
		case final AllInstances _ -> input -> input instanceof final TypeLibrary library
				? Stream.concat(library.getFbTypes(), library.getSubAppTypes()) : Stream.empty();
		case final SimpleFB _ -> fbTypes(LibraryElementPackage.Literals.SIMPLE_FB_TYPE);
		case final BasicFB _ -> fbTypes(LibraryElementPackage.Literals.BASIC_FB_TYPE);
		case final CompositeFB _ -> fbTypes(LibraryElementPackage.Literals.COMPOSITE_FB_TYPE);
		case final ServiceInterfaceFB _ -> fbTypes(LibraryElementPackage.Literals.SERVICE_INTERFACE_FB_TYPE);
		case final FunctionFB _ -> fbTypes(LibraryElementPackage.Literals.FUNCTION_FB_TYPE);
		case final TypedSubapp _ -> input -> input instanceof final TypeLibrary library
				? library.getSubAppTypes().map(TypeEntry.class::cast) : Stream.empty();
		default -> null;
		};
	}

	private static FBTypeSelectionContentProvider fbTypes(final EClass typeClass) {
		return new FBTypeSelectionContentProvider(entry -> entry.getTypeEClass() == typeClass);
	}

	private void toggleCollapsed() {
		if (QueryModelHelper.hasCollapsibleChildren(getModel())) {
			getDiagram().toggleCollapsed(getModel());
			refreshVisuals();
			getParent().refresh();
			refreshSourceConnections();
		}
	}
}
