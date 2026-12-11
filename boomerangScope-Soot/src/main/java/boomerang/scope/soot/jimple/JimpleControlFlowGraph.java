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
package boomerang.scope.soot.jimple;

import boomerang.scope.AbstractControlFlowGraph;
import boomerang.scope.Statement;
import soot.Body;
import soot.Unit;
import soot.jimple.IdentityStmt;
import soot.jimple.Stmt;
import soot.toolkits.graph.BriefUnitGraph;
import soot.toolkits.graph.DirectedGraph;

public class JimpleControlFlowGraph extends AbstractControlFlowGraph {

  protected final JimpleMethod method;

  public JimpleControlFlowGraph(JimpleMethod method) {
    this.method = method;
  }

  @Override
  protected void buildGraph() {
    Body body = method.getDelegate().getActiveBody();
    DirectedGraph<Unit> graph = new BriefUnitGraph(body);

    Unit first = body.getUnits().isEmpty() ? null : body.getUnits().getFirst();
    if (first != null) {
      addStartPoint(statement(first));
    }
    for (Unit head : graph.getHeads()) {
      // exception handlers ($e := @caughtexception) are heads of the graph, not of the method
      if (head != first && !(head instanceof IdentityStmt)) {
        addStartPoint(statement(head));
      }
    }
    for (Unit tail : graph.getTails()) {
      addEndPoint(statement(tail));
    }

    for (Unit unit : body.getUnits()) {
      Statement statement = statement(unit);
      addStatement(statement);
      for (Unit succ : graph.getSuccsOf(unit)) {
        addEdge(statement, statement(succ));
      }
    }
  }

  private Statement statement(Unit unit) {
    return JimpleStatement.create((Stmt) unit, method);
  }
}
