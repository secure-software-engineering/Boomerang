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
package boomerang.flowfunction;

import boomerang.scope.AllocVal;
import boomerang.scope.ControlFlowGraph;
import boomerang.scope.InvokeExpr;
import boomerang.scope.Method;
import boomerang.scope.Statement;
import boomerang.scope.Val;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Liveness of the locals of a method: a local is live after a statement if some path from there
 * reads it before writing it again.
 *
 * <p>A statement reads a local if one of the flow functions could do something with a fact of that
 * local there: as the right-hand side of an assignment, the base of a field or array access, the
 * operand of a cast, instanceof or length expression, a phi value, the base or an argument of a
 * call, the operand of a return statement or a local in the condition of an if statement.
 *
 * <p>The set of statements a local is live after is computed on first request and kept for the
 * lifetime of this object.
 */
public class LiveLocals {

  private final Map<Method, Map<Val, Set<Statement>>> liveAfter = new HashMap<>();

  /**
   * Whether {@code fact} is a local of {@code method} whose value no path from {@code statement}
   * reads anymore. {@code this}, the parameters, statics, unbalanced facts and any other value are
   * never dead.
   */
  public boolean isDeadAfter(Method method, Statement statement, Val fact) {
    Val local = fact instanceof AllocVal ? ((AllocVal) fact).getDelegate() : fact;
    if (local.isStatic() || local.isUnbalanced() || !local.isLocal()) {
      return false;
    }
    if (!method.isStatic() && method.getThisLocal().equals(local)) {
      return false;
    }
    if (method.getParameterLocals().contains(local) || !method.getLocals().contains(local)) {
      return false;
    }
    return !liveAfter
        .computeIfAbsent(method, m -> new HashMap<>())
        .computeIfAbsent(local, l -> computeLiveAfter(method.getControlFlowGraph(), l))
        .contains(statement);
  }

  /**
   * Whether {@code fact} is a local of {@code method} that {@code statement} does not read and no
   * path after it reads before writing it again: the fact on an edge into {@code statement} is the
   * last one of the local.
   */
  public boolean isDeadBefore(Method method, Statement statement, Val fact) {
    Val local = fact instanceof AllocVal ? ((AllocVal) fact).getDelegate() : fact;
    return !reads(statement, local) && isDeadAfter(method, statement, fact);
  }

  private static Set<Statement> computeLiveAfter(ControlFlowGraph cfg, Val local) {
    Set<Statement> liveAfter = new HashSet<>();
    // statements the local is live before
    Set<Statement> liveBefore = new HashSet<>();
    Deque<Statement> worklist = new ArrayDeque<>();
    for (Statement statement : cfg.getStatements()) {
      if (reads(statement, local)) {
        liveBefore.add(statement);
        worklist.add(statement);
      }
    }
    while (!worklist.isEmpty()) {
      Statement statement = worklist.poll();
      for (Statement pred : cfg.getPredsOf(statement)) {
        if (liveAfter.add(pred) && !writes(pred, local) && liveBefore.add(pred)) {
          worklist.add(pred);
        }
      }
    }
    return liveAfter.isEmpty() ? Collections.emptySet() : liveAfter;
  }

  private static boolean writes(Statement statement, Val local) {
    return statement.isAssignStmt() && statement.getLeftOp().equals(local);
  }

  static boolean reads(Statement statement, Val local) {
    if (statement.containsInvokeExpr()) {
      InvokeExpr invokeExpr = statement.getInvokeExpr();
      if (invokeExpr.isInstanceInvokeExpr() && invokeExpr.getBase().equals(local)) {
        return true;
      }
      if (invokeExpr.getArgs().contains(local)) {
        return true;
      }
    }
    if (statement.isReturnStmt()) {
      return statement.getReturnOp().equals(local);
    }
    if (statement.isIfStmt()) {
      return statement.getIfStmt().uses(local);
    }
    if (!statement.isAssignStmt()) {
      return false;
    }
    Val leftOp = statement.getLeftOp();
    Val rightOp = statement.getRightOp();
    if (rightOp.equals(local)) {
      return true;
    }
    if (statement.isFieldStore() && statement.getFieldStore().getBase().equals(local)) {
      return true;
    }
    if (statement.isFieldLoad() && statement.getFieldLoad().getBase().equals(local)) {
      return true;
    }
    if ((leftOp.isArrayRef() || rightOp.isArrayRef())
        && statement.getArrayBase().getBase().equals(local)) {
      return true;
    }
    if (rightOp.isCast() && rightOp.getCastOp().equals(local)) {
      return true;
    }
    if (rightOp.isInstanceOfExpr() && rightOp.getInstanceOfOp().equals(local)) {
      return true;
    }
    if (rightOp.isLengthExpr() && rightOp.getLengthOp().equals(local)) {
      return true;
    }
    return statement.isPhiStatement() && statement.getPhiVals().contains(local);
  }
}
