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
package boomerang.scope.opal.tac

import boomerang.scope.AbstractControlFlowGraph

class OpalControlFlowGraph(method: OpalMethod) extends AbstractControlFlowGraph {

  def get(): OpalControlFlowGraph = {
    getStatements

    this
  }

  override protected def buildGraph(): Unit = {
    val graph = method.tac.cfg

    // Besides the first statement, the heads are the first statements of exception handlers,
    // which are heads of the graph, but not of the method
    graph.statements.find(graph.heads.contains).foreach(first => addStartPoint(new OpalStatement(first, method)))

    graph.tails.foreach(stmt => addEndPoint(new OpalStatement(stmt, method)))

    method.tac.statements.foreach(stmt => {
      val statement = new OpalStatement(stmt, method)
      addStatement(statement)

      graph
        .successors(stmt)
        .foreach(succ => addEdge(statement, new OpalStatement(succ, method)))
    })
  }
}
