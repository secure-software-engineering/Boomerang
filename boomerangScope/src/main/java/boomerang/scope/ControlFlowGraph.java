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
package boomerang.scope;

import de.fraunhofer.iem.Location;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

public interface ControlFlowGraph {

  Collection<Statement> getStartPoints();

  Collection<Statement> getEndPoints();

  Collection<Statement> getSuccsOf(Statement curr);

  Collection<Statement> getPredsOf(Statement curr);

  List<Statement> getStatements();

  /**
   * Returns the edges over which control reaches a statement: one edge per predecessor and, for a
   * start point, the {@link #isEntryEdge(Edge) entry edge}.
   *
   * <p>The solvers keep facts on edges, and the backward analysis applies a statement when it steps
   * onto an edge into that statement. A start point may have no predecessor, so it is applied only
   * on its entry edge.
   */
  default Collection<Edge> getIncomingEdges(Statement statement) {
    Collection<Edge> edges = new ArrayList<>();
    for (Statement pred : getPredsOf(statement)) {
      edges.add(new Edge(pred, statement));
    }
    if (getStartPoints().contains(statement) && !getPredsOf(statement).contains(statement)) {
      edges.add(new Edge(statement, statement));
    }
    return edges;
  }

  /**
   * Whether the edge is the entry edge {@code (sp, sp)} of a start point {@code sp}. A fact on it
   * holds before {@code sp}: the forward analysis enters the method there, and the backward
   * analysis leaves it.
   *
   * <p>A start point that jumps to itself has an equal edge in the graph. Such a statement changes
   * no facts, so the two do not have to be told apart.
   */
  default boolean isEntryEdge(Edge edge) {
    return edge.getStart().equals(edge.getTarget()) && getStartPoints().contains(edge.getStart());
  }

  class Edge extends Pair<Statement, Statement> implements Location {
    public Edge(Statement start, Statement target) {
      super(start, target);
      if (!start.equals(EpsilonStatement.getInstance())
          && !start.getMethod().equals(target.getMethod())) {
        throw new RuntimeException("Illegal Control Flow Graph Edge constructed");
      }
    }

    public Statement getStart() {
      return getX();
    }

    public Statement getTarget() {
      return getY();
    }

    public Method getMethod() {
      return getStart().getMethod();
    }

    public static Edge epsilon() {
      return new Edge(EpsilonStatement.getInstance(), EpsilonStatement.getInstance());
    }

    @Override
    public String toString() {
      return getStart() + " -> " + getTarget();
    }

    @Override
    public boolean accepts(Location other) {
      return this.equals(other);
    }
  }
}
