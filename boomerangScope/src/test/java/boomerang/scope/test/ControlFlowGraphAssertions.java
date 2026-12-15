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
package boomerang.scope.test;

import boomerang.scope.ControlFlowGraph;
import boomerang.scope.ControlFlowGraph.Edge;
import boomerang.scope.Statement;
import java.util.Collection;

/**
 * Checks what the solvers expect from the control flow graph of every scope. It throws {@link
 * AssertionError}s, since this module does not depend on a test framework.
 */
public final class ControlFlowGraphAssertions {

  private ControlFlowGraphAssertions() {}

  /**
   * The only start point is the first statement of the body, and its entry edge is one of its
   * incoming edges, but not an edge of the graph. Returns the start point.
   */
  public static Statement assertSingleStartPoint(ControlFlowGraph cfg) {
    check(cfg.getStartPoints().size() == 1, "one start point: " + cfg.getStartPoints());
    Statement start = cfg.getStartPoints().iterator().next();
    check(start.equals(cfg.getStatements().get(0)), "start point is the first statement: " + start);

    Edge entryEdge = new Edge(start, start);
    check(cfg.isEntryEdge(entryEdge), "entry edge of " + start);
    check(!cfg.getPredsOf(start).contains(start), "start point is not its own predecessor");
    check(cfg.getIncomingEdges(start).contains(entryEdge), "start point is entered on entry edge");
    check(
        cfg.getIncomingEdges(start).size() == cfg.getPredsOf(start).size() + 1,
        "one incoming edge per predecessor and the entry edge");
    return start;
  }

  /** Statements other than the start points have one incoming edge per predecessor. */
  public static void assertIncomingEdges(ControlFlowGraph cfg) {
    for (Statement statement : cfg.getStatements()) {
      if (cfg.getStartPoints().contains(statement)) {
        continue;
      }
      Collection<Edge> edges = cfg.getIncomingEdges(statement);
      check(edges.size() == cfg.getPredsOf(statement).size(), "incoming edges of " + statement);
      for (Edge edge : edges) {
        check(edge.getTarget().equals(statement), edge + " leads to " + statement);
        check(cfg.getPredsOf(statement).contains(edge.getStart()), edge + " starts at predecessor");
        check(cfg.getSuccsOf(edge.getStart()).contains(statement), edge + " is in the graph");
        check(!cfg.isEntryEdge(edge), edge + " is no entry edge");
      }
    }
  }

  private static void check(boolean condition, String message) {
    if (!condition) {
      throw new AssertionError(message);
    }
  }
}
