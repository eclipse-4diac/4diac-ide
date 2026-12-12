/*******************************************************************************
 * Copyright (c) 2019, 2025 fortiss GmbH, Johannes Kepler University, 
 *                          TU Wien/ACIN, Martin Erich Jobst,
 *                          Primetals Technologies Austria GmbH
 * 
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * http://www.eclipse.org/legal/epl-2.0.
 * 
 * SPDX-License-Identifier: EPL-2.0
 * 
 * Contributors:
 *   Martin Jobst
 *     - initial API and implementation and/or initial documentation
 *     - adopt new ST language support
 *   Alois Zoitl
 *     - Add internal var generation, fix adapter generation
 *   Martin Melik Merkumians - adds generation of initial value assignment
 *******************************************************************************/
package org.eclipse.fordiac.ide.export.forte_ng.basic

import java.nio.file.Path
import java.util.Map
import java.util.Set
import org.eclipse.fordiac.ide.export.forte_ng.base.BaseFBImplTemplate
import org.eclipse.fordiac.ide.export.language.ILanguageSupport
import org.eclipse.fordiac.ide.export.language.ILanguageSupportFactory
import org.eclipse.fordiac.ide.model.libraryElement.AdapterFB
import org.eclipse.fordiac.ide.model.libraryElement.BasicFBType
import org.eclipse.fordiac.ide.model.libraryElement.ECState
import org.eclipse.fordiac.ide.model.libraryElement.ECTransition
import org.eclipse.fordiac.ide.model.libraryElement.Event
import org.eclipse.fordiac.ide.model.libraryElement.INamedElement

import static extension org.eclipse.fordiac.ide.export.forte_ng.util.ForteNgExportUtil.*

class BasicFBImplTemplate extends BaseFBImplTemplate<BasicFBType> {
	final Map<ECTransition, ILanguageSupport> transitionLanguageSupport

	new(BasicFBType type, String name, Path prefix, Map<?, ?> options) {
		super(type, name, prefix, "CBasicFB", options)
		transitionLanguageSupport = type.ECC.ECTransition.toInvertedMap [
			ILanguageSupportFactory.createLanguageSupport("forte_ng", it, options)
		]
	}

	def protected generateStates() '''
		«FOR state : type.ECC.ECState»
			«state.generateState»
			
		«ENDFOR»
	'''

	def protected generateState(ECState state) '''
		void «FBClassName»::enterState«state.name»(CEventChainExecutionThread *const«IF hasOutputEvent(state)» paECET«ENDIF») {
		  mECCState = «state.generateStateName»;
		  «FOR action : state.ECAction»
		  	«IF action.algorithm !== null»
		  		alg_«action.algorithm»();
		  	«ENDIF»
		  	«IF action.outputEvent !== null»
		  		«action.outputEvent.generateSendEvent»
		  	«ENDIF»
		  «ENDFOR»
		}
	'''

	def private static hasOutputEvent(ECState state) {
		return state.ECAction.exists[it.output !== null];
	}

	override generateExecuteEvent() '''
		void «FBClassName»::executeEvent(TEventID paEIID, CEventChainExecutionThread *const paECET) {
		  do {
		    switch(mECCState) {
		      «FOR state : type.ECC.ECState»
		      	case «state.generateStateName»:
		      	  «FOR transition : state.outTransitions SEPARATOR "\nelse"»
		      	  	if(«transition.generateTransitionCondition») enterState«transition.destination.name»(paECET);
		      	  «ENDFOR»
		      	  «IF !state.outTransitions.empty»else «ENDIF»return; //no transition cleared
		      	  «IF !state.outTransitions.empty»break;«ENDIF»
		      «ENDFOR»
		      default:
		        DEVLOG_ERROR("The state is not in the valid range! The state value is: %d. The max value can be: «type.ECC.ECState.size».", mECCState.operator TForteUInt16 ());
		        mECCState = 0; // 0 is always the initial state
		        return;
		    }
		    paEIID = cgInvalidEventID; // we have to clear the event after the first check in order to ensure correct behavior
		  } while(true);
		}
		
		«generateStates»
	'''

	def protected generateTransitionCondition(ECTransition transition) {
		switch (it : transition) {
			case conditionEvent !== null && !conditionExpression.nullOrEmpty: //
			'''(«generateTransitionEvent(transition.conditionEvent)» == paEIID) && («transitionLanguageSupport.get(transition)?.generate(emptyMap)»)'''
			case conditionEvent !== null: //
			'''«generateTransitionEvent(transition.conditionEvent)» == paEIID'''
			case !conditionExpression.nullOrEmpty:
				if (conditionExpression == "1") {
					"1"
				} else {
					transitionLanguageSupport.get(transition)?.generate(emptyMap)
				}
			default:
				"1"
		}
	}

	def protected generateTransitionEvent(Event event) {
		var fbNetworkElement = event.blockFBNetworkElement
		if (fbNetworkElement instanceof AdapterFB) {
			return '''«fbNetworkElement.generateName»->«event.generateName»()'''
		}
		event.generateEventID
	}

	def protected generateStateName(ECState state) '''scmState«state.name»'''

	override getErrors() {
		(super.getErrors + transitionLanguageSupport.values.filterNull.flatMap [
			getErrors
		].toSet).toList
	}

	override getWarnings() {
		(super.getWarnings + transitionLanguageSupport.values.filterNull.flatMap [
			getWarnings
		].toSet).toList
	}

	override getInfos() {
		(super.getInfos + transitionLanguageSupport.values.filterNull.flatMap [
			getInfos
		].toSet).toList
	}

	override Set<INamedElement> getDependencies(Map<?, ?> options) {
		(super.getDependencies(options) + transitionLanguageSupport.values.filterNull.flatMap [
			getDependencies(options)
		]).toSet
	}
}
