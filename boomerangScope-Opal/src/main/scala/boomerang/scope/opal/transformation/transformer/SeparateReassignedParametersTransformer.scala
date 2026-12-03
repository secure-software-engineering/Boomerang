/**
 * ***************************************************************************** 
 * Copyright (c) 2018 Fraunhofer IEM, Paderborn, Germany
 * <p>
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * http://www.eclipse.org/legal/epl-2.0.
 * <p>
 * SPDX-License-Identifier: EPL-2.0
 * <p>
 * Contributors:
 *   Johannes Spaeth - initial API and implementation
 * *****************************************************************************
 */
package boomerang.scope.opal.transformation.transformer

import boomerang.scope.opal.transformation.ParameterValueLocal
import boomerang.scope.opal.transformation.StmtGraph
import boomerang.scope.opal.transformation.TacLocal
import org.opalj.tac.Assignment
import org.opalj.tac.Stmt

/**
 * Gives each reassigned parameter register `r0` a definition `r0$param = p0` that is never
 * redefined, plus a copy `r0 = r0$param`, so that values the callee assigns to `r0` are not mapped
 * back to the caller's argument.
 */
object SeparateReassignedParametersTransformer {

  /** Position of the inserted copies; -1 marks the parameter definitions themselves. */
  private final val PARAMETER_COPY = -3

  def apply(stmtGraph: StmtGraph): StmtGraph = {
    val parameterDefinitions = stmtGraph.statements
      .filter(stmt => stmt.pc == -1)
      .map(stmt => stmt.asAssignment)
    if (parameterDefinitions.isEmpty) {
      return stmtGraph
    }

    // Locals that are assigned anywhere besides the parameter definitions, collected in one pass
    val redefined: Set[TacLocal] = stmtGraph.statements
      .filter(stmt => stmt.pc != -1 && stmt.isAssignment)
      .map(stmt => stmt.asAssignment.targetVar)
      .toSet

    var result = stmtGraph
    var insertionPoint: Stmt[TacLocal] = parameterDefinitions.last
    var copies = List.empty[Stmt[TacLocal]]

    parameterDefinitions.foreach(definition => {
      val parameter = definition.targetVar
      if (!parameter.isThisLocal && redefined.contains(parameter)) {
        val original =
          new ParameterValueLocal(parameter.id, parameter.cTpe, parameter.name)
        val renamed = Assignment[TacLocal](definition.pc, original, definition.expr)

        result = result.replace(definition, renamed)
        if (insertionPoint == definition) {
          insertionPoint = renamed
        }
        copies = copies :+ Assignment[TacLocal](PARAMETER_COPY, parameter, original)
      }
    })

    // Insert after the last parameter definition, which nothing branches to, so a loop at the start
    // of the method cannot re-execute the copies
    copies.foreach(copy => {
      result = result.insertAfter(copy, insertionPoint)
      insertionPoint = copy
    })

    result
  }
}
