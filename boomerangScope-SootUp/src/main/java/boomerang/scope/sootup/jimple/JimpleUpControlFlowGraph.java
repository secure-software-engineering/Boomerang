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
package boomerang.scope.sootup.jimple;

import boomerang.scope.AbstractControlFlowGraph;
import boomerang.scope.Statement;
import sootup.core.jimple.common.stmt.JIdentityStmt;
import sootup.core.jimple.common.stmt.Stmt;

public class JimpleUpControlFlowGraph extends AbstractControlFlowGraph {

  private final JimpleUpMethod method;
  private final sootup.core.graph.ControlFlowGraph<?> graph;

  public JimpleUpControlFlowGraph(JimpleUpMethod method) {
    this.method = method;
    this.graph = method.getDelegate().getBody().getControlFlowGraph();
  }

  @Override
  protected void buildGraph() {
    Stmt first = graph.getStartingStmt();
    if (first != null) {
      addStartPoint(statement(first));
    }
    for (Stmt head : graph.getEntrypoints()) {
      // exception handlers ($e := @caughtexception) are entry points of the graph, not of the
      // method
      if (head != first && !(head instanceof JIdentityStmt)) {
        addStartPoint(statement(head));
      }
    }
    for (Stmt tail : graph.getTails()) {
      addEndPoint(statement(tail));
    }

    for (Stmt stmt : method.getDelegate().getBody().getStmts()) {
      Statement statement = statement(stmt);
      addStatement(statement);
      for (Stmt successor : graph.successors(stmt)) {
        addEdge(statement, statement(successor));
      }
    }
  }

  private Statement statement(Stmt stmt) {
    return JimpleUpStatement.create(stmt, method);
  }
}
