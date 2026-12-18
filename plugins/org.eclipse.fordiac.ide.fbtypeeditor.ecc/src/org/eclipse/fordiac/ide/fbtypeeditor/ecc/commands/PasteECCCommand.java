/*******************************************************************************
 * Copyright (c) 2026 Vikash Kumar Sinha
 *
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * http://www.eclipse.org/legal/epl-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0
 *
 * Contributors:
 *   Vikash Kumar Sinha
 *     - initial API and implementation and/or initial documentation
 *******************************************************************************/
package org.eclipse.fordiac.ide.fbtypeeditor.ecc.commands;

import java.util.ArrayList;
import java.util.List;

import org.eclipse.emf.ecore.util.EcoreUtil;
import org.eclipse.fordiac.ide.fbtypeeditor.ecc.actions.ECCCopyPasteData;
import org.eclipse.fordiac.ide.fbtypeeditor.ecc.actions.ECCCopyPasteData.TransitionCopyData;
import org.eclipse.fordiac.ide.fbtypeeditor.ecc.contentprovider.ECCContentAndLabelProvider;
import org.eclipse.fordiac.ide.gef.utilities.ElementSelector;
import org.eclipse.fordiac.ide.model.NameRepository;
import org.eclipse.fordiac.ide.model.libraryElement.ECAction;
import org.eclipse.fordiac.ide.model.libraryElement.ECC;
import org.eclipse.fordiac.ide.model.libraryElement.ECState;
import org.eclipse.fordiac.ide.model.libraryElement.ECTransition;
import org.eclipse.fordiac.ide.model.libraryElement.Event;
import org.eclipse.fordiac.ide.model.libraryElement.LibraryElementFactory;
import org.eclipse.fordiac.ide.model.libraryElement.Position;
import org.eclipse.gef.commands.Command;

public class PasteECCCommand extends Command {

	private record PastedTransition(ECTransition transition, ECState source, ECState destination) {
	}

	private final ECCCopyPasteData data;
	private final ECC ecc;
	private final Position refPos;
	private final List<ECState> pasted = new ArrayList<>();
	private final List<PastedTransition> pastedTransitions = new ArrayList<>();

	public PasteECCCommand(final ECCCopyPasteData data, final ECC ecc, final Position refPos) {
		this.data = data;
		this.ecc = ecc;
		this.refPos = refPos;
	}

	@Override
	public boolean canExecute() {
		return (data != null) && !data.isEmpty() && (ecc != null) && (refPos != null)
				&& (data.sourceType() == ecc.getBasicFBType());
	}

	@Override
	public void execute() {
		pasted.clear();
		pastedTransitions.clear();

		final List<Event> validOutputs = ECCContentAndLabelProvider.getOutputEvents(ecc.getBasicFBType());
		final double minX = data.states().stream().mapToDouble(s -> s.getPosition().getX()).min().orElse(0.0);
		final double minY = data.states().stream().mapToDouble(s -> s.getPosition().getY()).min().orElse(0.0);

		final double deltaX = refPos.getX() - minX;
		final double deltaY = refPos.getY() - minY;

		for (final ECState src : data.states()) {
			final ECState copy = EcoreUtil.copy(src);
			for (final ECAction action : copy.getECAction()) {
				if ((action.getOutput() != null) && !validOutputs.contains(action.getOutput())) {
					action.setOutput(null);
				}
			}
			final Position pos = LibraryElementFactory.eINSTANCE.createPosition();
			pos.setX(src.getPosition().getX() + deltaX);
			pos.setY(src.getPosition().getY() + deltaY);
			copy.setPosition(pos);

			ecc.getECState().add(copy);
			copy.setName(NameRepository.createUniqueName(copy, src.getName()));
			pasted.add(copy);
		}

		final List<Event> validInputs = data.transitions().isEmpty() ? List.of()
				: ECCContentAndLabelProvider.getInputEvents(ecc.getBasicFBType());
		for (final TransitionCopyData t : data.transitions()) {
			if ((t.sourceIndex() < 0) || (t.sourceIndex() >= pasted.size()) || (t.destIndex() < 0)
					|| (t.destIndex() >= pasted.size())) {
				continue;
			}
			final ECState source = pasted.get(t.sourceIndex());
			final ECState dest = pasted.get(t.destIndex());

			final ECTransition transition = LibraryElementFactory.eINSTANCE.createECTransition();
			if ((t.conditionEvent() != null) && validInputs.contains(t.conditionEvent())) {
				transition.setConditionEvent(t.conditionEvent());
			}
			if (t.conditionExpression() != null) {
				transition.setConditionExpression(t.conditionExpression());
			}
			if (t.comment() != null) {
				transition.setComment(t.comment());
			}
			if (t.position() != null) {
				final Position pos = LibraryElementFactory.eINSTANCE.createPosition();
				pos.setX(t.position().getX() + deltaX);
				pos.setY(t.position().getY() + deltaY);
				transition.setPosition(pos);
			}

			ecc.getECTransition().add(transition);
			transition.setSource(source);
			transition.setDestination(dest);
			pastedTransitions.add(new PastedTransition(transition, source, dest));
		}

		ElementSelector.selectViewObjects(pasted);
	}

	@Override
	public void undo() {
		for (final PastedTransition pt : pastedTransitions) {
			pt.transition().setSource(null);
			pt.transition().setDestination(null);
			ecc.getECTransition().remove(pt.transition());
		}
		for (final ECState state : pasted) {
			final var actions = List.copyOf(state.getECAction());
			state.getECAction().clear();
			ecc.getECState().remove(state);
			state.getECAction().addAll(actions);
		}
	}

	@Override
	public void redo() {
		ecc.getECState().addAll(pasted);
		for (final PastedTransition pt : pastedTransitions) {
			ecc.getECTransition().add(pt.transition());
			pt.transition().setSource(pt.source());
			pt.transition().setDestination(pt.destination());
		}
		ElementSelector.selectViewObjects(pasted);
	}
}
