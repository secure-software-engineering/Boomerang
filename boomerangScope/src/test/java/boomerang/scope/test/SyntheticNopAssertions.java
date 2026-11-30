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
import boomerang.scope.Statement;
import boomerang.scope.SyntheticNopStatement;
import boomerang.scope.SyntheticNopStatement.Kind;
import java.util.List;

/**
 * Checks the synthetic nop statements that every scope adds to its control flow graphs. It throws
 * {@link AssertionError}s, since this module does not depend on a test framework.
 */
public final class SyntheticNopAssertions {

  private SyntheticNopAssertions() {}

  /**
   * The only start point is an entry nop without predecessors and the first statement of the graph,
   * followed by the method's first statement or the target nop in front of it.
   */
  public static SyntheticNopStatement assertEntryNop(ControlFlowGraph cfg) {
    check(cfg.getStartPoints().size() == 1, "one start point: " + cfg.getStartPoints());
    Statement start = cfg.getStartPoints().iterator().next();
    check(isNop(start, Kind.ENTRY), "start point is an entry nop: " + start);
    SyntheticNopStatement entry = (SyntheticNopStatement) start;

    check(cfg.getPredsOf(entry).isEmpty(), "entry nop has no predecessors");
    checkSingleSuccessor(cfg, entry);
    check(entry.equals(cfg.getStatements().get(0)), "entry nop is the first statement");
    if (isNop(entry.getNext(), Kind.TARGET)) {
      checkTarget(cfg, (SyntheticNopStatement) entry.getNext());
    }
    return entry;
  }

  /**
   * The two branches of each if statement leave it on edges of their own, and every statement they
   * lead to is reached through a target nop, its only predecessor. Returns the number of if
   * statements.
   */
  public static int assertBranchNops(ControlFlowGraph cfg) {
    int ifStatements = 0;
    for (Statement statement : cfg.getStatements()) {
      if (!statement.isIfStmt()) {
        continue;
      }
      ifStatements++;

      check(cfg.getSuccsOf(statement).size() == 2, "two branches of " + statement);
      for (Statement succ : cfg.getSuccsOf(statement)) {
        if (isNop(succ, Kind.BRANCH)) {
          SyntheticNopStatement branch = (SyntheticNopStatement) succ;
          check(statement.equals(branch.getIfStatement()), "branch nop follows its if statement");
          check(
              List.of(statement).equals(List.copyOf(cfg.getPredsOf(branch))),
              "if statement is the only predecessor of its branch nop");
          checkSingleSuccessor(cfg, branch);
          check(cfg.getStatements().contains(branch), "branch nop is a statement of the graph");
          succ = branch.getNext();
        }
        check(isNop(succ, Kind.TARGET), "branch leads to a target nop: " + succ);
        checkTarget(cfg, (SyntheticNopStatement) succ);
      }
    }
    return ifStatements;
  }

  /** The number of edges into the method's first statement. */
  public static long countEdgesIntoFirstStatement(ControlFlowGraph cfg) {
    SyntheticNopStatement entry = assertEntryNop(cfg);
    return cfg.getPredsOf(entry.getNext()).size();
  }

  /** A target nop is the only predecessor of the IR statement it leads to. */
  private static void checkTarget(ControlFlowGraph cfg, SyntheticNopStatement target) {
    checkSingleSuccessor(cfg, target);
    Statement next = target.getNext();
    check(!(next instanceof SyntheticNopStatement), "target nop leads to the IR: " + next);
    // the solvers handle a statement once per incoming edge, so it has only one
    check(
        List.of(target).equals(List.copyOf(cfg.getPredsOf(next))),
        "target nop is the only predecessor of " + next);
    check(cfg.getStatements().contains(target), "target nop is a statement of the graph");
  }

  private static void checkSingleSuccessor(ControlFlowGraph cfg, SyntheticNopStatement nop) {
    check(
        List.of(nop.getNext()).equals(List.copyOf(cfg.getSuccsOf(nop))),
        "the only successor of " + nop.getKind() + " nop is " + nop.getNext());
    check(cfg.getPredsOf(nop.getNext()).contains(nop), nop.getNext() + " follows its nop");
  }

  private static boolean isNop(Statement statement, Kind kind) {
    return statement instanceof SyntheticNopStatement
        && ((SyntheticNopStatement) statement).getKind() == kind;
  }

  private static void check(boolean condition, String message) {
    if (!condition) {
      throw new AssertionError(message);
    }
  }
}
