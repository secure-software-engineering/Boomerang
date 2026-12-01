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
 * A control flow graph that adds the {@link SyntheticNopStatement}s the solvers need to the graph
 * of the underlying IR, so that a frontend does not have to change its bodies for Boomerang.
 *
 * <p>A subclass reports its graph in {@link #buildGraph()}. The graph then gets
 *
 * <ul>
 *   <li>an {@link SyntheticNopStatement.Kind#ENTRY} nop as the start point of the method, followed
 *       by the statement reported with {@link #setEntry(Statement)},
 *   <li>a {@link SyntheticNopStatement.Kind#TARGET} nop in front of each statement an if statement
 *       leads to, which all edges into that statement go through, and
 *   <li>a {@link SyntheticNopStatement.Kind#BRANCH} nop on the second branch of an if statement
 *       whose branches lead to the same statement.
 * </ul>
 */
public abstract class AbstractControlFlowGraph implements ControlFlowGraph {

  private boolean built = false;
  private Statement entry;
  private final List<Statement> statements = new ArrayList<>();
  private final Set<Statement> startPoints = new LinkedHashSet<>();
  private final Set<Statement> endPoints = new LinkedHashSet<>();
  private final Map<Statement, Set<Statement>> successors = new LinkedHashMap<>();
  private final Map<Statement, Set<Statement>> predecessors = new LinkedHashMap<>();

  /**
   * Reports the graph of the underlying IR with {@link #addStatement(Statement)}, {@link
   * #addEdge(Statement, Statement)}, {@link #setEntry(Statement)}, {@link
   * #addStartPoint(Statement)} and {@link #addEndPoint(Statement)}.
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

  /** Sets the first statement of the method, which the entry nop leads to. */
  protected final void setEntry(Statement first) {
    entry = first;
  }

  /**
   * Adds a start point besides the entry nop, e.g. a statement no other statement reaches. The
   * first statement of an exception handler is not one: it is a head of the graph, but the method
   * is not entered there.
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

    List<Statement> irStatements = new ArrayList<>(statements);
    statements.clear();
    Set<Statement> irStartPoints = new LinkedHashSet<>(startPoints);
    startPoints.clear();

    // the statements the if statements lead to, in the order of the body
    Set<Statement> branchTargets = new LinkedHashSet<>();
    List<Statement> collapsedIfs = new ArrayList<>();
    for (Statement statement : irStatements) {
      if (statement.isIfStmt()) {
        Set<Statement> targets = successors.getOrDefault(statement, Set.of());
        branchTargets.addAll(targets);
        if (targets.size() == 1) {
          collapsedIfs.add(statement);
        }
      }
    }

    Map<Statement, SyntheticNopStatement> targetNops = new LinkedHashMap<>();
    for (Statement target : branchTargets) {
      targetNops.put(target, precede(target));
    }
    Map<Statement, SyntheticNopStatement> branchNops = new LinkedHashMap<>();
    for (Statement ifStatement : collapsedIfs) {
      // both branches lead to the target nop: give the second one an edge of its own
      Statement targetNop = successors.get(ifStatement).iterator().next();
      SyntheticNopStatement branchNop = SyntheticNopStatement.branch(ifStatement, targetNop);
      addEdge(ifStatement, branchNop);
      addEdge(branchNop, targetNop);
      branchNops.put(ifStatement, branchNop);
    }

    if (entry != null) {
      // a loop head as first statement is reached through its target nop
      Statement first = targetNops.containsKey(entry) ? targetNops.get(entry) : entry;
      SyntheticNopStatement entryNop = SyntheticNopStatement.entry(entry.getMethod(), first);
      statements.add(entryNop);
      startPoints.add(entryNop);
      addEdge(entryNop, first);
    }
    irStartPoints.remove(entry);
    startPoints.addAll(irStartPoints);

    for (Statement statement : irStatements) {
      SyntheticNopStatement targetNop = targetNops.get(statement);
      if (targetNop != null) {
        statements.add(targetNop);
      }
      statements.add(statement);
      SyntheticNopStatement branchNop = branchNops.get(statement);
      if (branchNop != null) {
        statements.add(branchNop);
      }
    }
  }

  /** Routes every edge into {@code target} through a new target nop, and returns the nop. */
  private SyntheticNopStatement precede(Statement target) {
    SyntheticNopStatement nop = SyntheticNopStatement.target(target);
    for (Statement pred : new ArrayList<>(predecessors.getOrDefault(target, Set.of()))) {
      successors.get(pred).remove(target);
      addEdge(pred, nop);
    }
    predecessors.remove(target);
    addEdge(nop, target);
    return nop;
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
