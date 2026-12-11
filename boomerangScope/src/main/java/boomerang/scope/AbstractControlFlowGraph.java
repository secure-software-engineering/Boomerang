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

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * A control flow graph that a frontend fills once, on first access, with the graph of its IR by
 * implementing {@link #buildGraph()}.
 */
public abstract class AbstractControlFlowGraph implements ControlFlowGraph {

  private boolean built = false;
  private final List<Statement> statements = new ArrayList<>();
  private final Set<Statement> startPoints = new LinkedHashSet<>();
  private final Set<Statement> endPoints = new LinkedHashSet<>();
  private final Map<Statement, Set<Statement>> successors = new LinkedHashMap<>();
  private final Map<Statement, Set<Statement>> predecessors = new LinkedHashMap<>();

  /**
   * Reports the graph of the underlying IR with {@link #addStatement(Statement)}, {@link
   * #addEdge(Statement, Statement)}, {@link #addStartPoint(Statement)} and {@link
   * #addEndPoint(Statement)}.
   */
  protected abstract void buildGraph();

  /** Adds a statement of the IR, in the order of the method's body. */
  protected final void addStatement(Statement statement) {
    statements.add(statement);
  }

  /** Adds the normal control flow edge from {@code from} to {@code to}. */
  protected final void addEdge(Statement from, Statement to) {
    successors.computeIfAbsent(from, k -> new LinkedHashSet<>()).add(to);
    predecessors.computeIfAbsent(to, k -> new LinkedHashSet<>()).add(from);
  }

  /**
   * Adds a statement the method is entered at. This is the first statement of the body, which may
   * have predecessors if it is the head of a loop, but not the first statement of an exception
   * handler: it is a head of the graph, but the method is not entered there.
   */
  protected final void addStartPoint(Statement statement) {
    startPoints.add(statement);
  }

  protected final void addEndPoint(Statement statement) {
    endPoints.add(statement);
  }

  private void build() {
    if (built) {
      return;
    }
    built = true;
    buildGraph();
  }

  @Override
  public Collection<Statement> getStartPoints() {
    build();
    return Collections.unmodifiableSet(startPoints);
  }

  @Override
  public Collection<Statement> getEndPoints() {
    build();
    return Collections.unmodifiableSet(endPoints);
  }

  @Override
  public Collection<Statement> getSuccsOf(Statement curr) {
    build();
    return Collections.unmodifiableSet(successors.getOrDefault(curr, Set.of()));
  }

  @Override
  public Collection<Statement> getPredsOf(Statement curr) {
    build();
    return Collections.unmodifiableSet(predecessors.getOrDefault(curr, Set.of()));
  }

  @Override
  public List<Statement> getStatements() {
    build();
    return Collections.unmodifiableList(statements);
  }
}
