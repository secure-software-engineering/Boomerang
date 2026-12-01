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

import java.util.Collection;
import java.util.Objects;

/**
 * A statement without effect that {@link AbstractControlFlowGraph} adds to a method's control flow
 * graph. It does not exist in the underlying IR, which stays unchanged.
 *
 * <p>The solvers keep every fact on an edge {@code (a, b)}: the forward analysis applies {@code a},
 * the backward analysis applies {@code b}. Three places in a raw graph do not fit that model:
 *
 * <ul>
 *   <li>The first statement of a method has no predecessor, so the backward analysis never applies
 *       it, and a loop head as first statement would be treated as the method's entry. An {@link
 *       Kind#ENTRY} nop becomes the start point of the method, followed by its first statement.
 *   <li>A statement that a branch leads to is often reached on several edges, e.g. from the if
 *       statement and from the end of the then branch. The solvers handle a statement, and the call
 *       it contains, once per incoming edge. A {@link Kind#TARGET} nop becomes its only
 *       predecessor, so it is reached on a single edge.
 *   <li>The two branches of an if statement can lead to the same statement and then share a single
 *       edge. A {@link Kind#BRANCH} nop on one of them gives each branch an edge of its own.
 * </ul>
 */
public final class SyntheticNopStatement extends Statement {

  public enum Kind {
    /** The start point of a method, followed by its first statement or that statement's target. */
    ENTRY,
    /** The only predecessor of a statement that a branch leads to. */
    TARGET,
    /** The second branch of an if statement whose branches lead to the same statement. */
    BRANCH
  }

  private final Kind kind;
  private final Statement ifStatement;
  private final Statement next;
  private final int hashCode;

  private SyntheticNopStatement(Method method, Kind kind, Statement ifStatement, Statement next) {
    super(method);
    this.kind = kind;
    this.ifStatement = ifStatement;
    this.next = next;
    // the solvers hash statements in every edge and node they look up
    this.hashCode = Objects.hash(super.hashCode(), kind.ordinal(), ifStatement, next);
  }

  /**
   * The start point of {@code method}, whose single successor is {@code first}: its first
   * statement, or the target nop in front of it.
   */
  public static SyntheticNopStatement entry(Method method, Statement first) {
    return new SyntheticNopStatement(method, Kind.ENTRY, null, first);
  }

  /** The only predecessor of {@code target}, a statement that a branch leads to. */
  public static SyntheticNopStatement target(Statement target) {
    return new SyntheticNopStatement(target.getMethod(), Kind.TARGET, null, target);
  }

  /**
   * The second branch of {@code ifStatement}, whose branches both lead to {@code next}, the {@link
   * Kind#TARGET} nop of their common target.
   */
  public static SyntheticNopStatement branch(Statement ifStatement, Statement next) {
    return new SyntheticNopStatement(ifStatement.getMethod(), Kind.BRANCH, ifStatement, next);
  }

  public Kind getKind() {
    return kind;
  }

  /** The if statement of a {@link Kind#BRANCH} nop, or null for the other kinds. */
  public Statement getIfStatement() {
    return ifStatement;
  }

  /** The single successor of this nop. */
  public Statement getNext() {
    return next;
  }

  @Override
  public boolean containsInvokeExpr() {
    return false;
  }

  @Override
  public Field getWrittenField() {
    throw new RuntimeException("Synthetic nop statement is not a field write statement");
  }

  @Override
  public boolean isFieldWriteWithBase(Val base) {
    return false;
  }

  @Override
  public Field getLoadedField() {
    throw new RuntimeException("Synthetic nop statement is not a field load statement");
  }

  @Override
  public boolean isFieldLoadWithBase(Val base) {
    return false;
  }

  @Override
  public boolean isParameter(Val value) {
    return false;
  }

  @Override
  public boolean assignsValue(Val value) {
    return false;
  }

  @Override
  public boolean isReturnOperator(Val val) {
    return false;
  }

  @Override
  public boolean uses(Val value) {
    return false;
  }

  @Override
  public boolean isAssignStmt() {
    return false;
  }

  @Override
  public Val getLeftOp() {
    throw new RuntimeException("Synthetic nop statement is not an assign statement");
  }

  @Override
  public Val getRightOp() {
    throw new RuntimeException("Synthetic nop statement is not an assign statement");
  }

  @Override
  public boolean isInstanceOfStatement(Val fact) {
    return false;
  }

  @Override
  public boolean isCast() {
    return false;
  }

  @Override
  public boolean isPhiStatement() {
    return false;
  }

  @Override
  public InvokeExpr getInvokeExpr() {
    throw new RuntimeException("Synthetic nop statement has no invoke expression");
  }

  @Override
  public boolean isReturnStmt() {
    return false;
  }

  @Override
  public boolean isThrowStmt() {
    return false;
  }

  @Override
  public boolean isIfStmt() {
    return false;
  }

  @Override
  public IfStatement getIfStmt() {
    throw new RuntimeException("Synthetic nop statement is not an if statement");
  }

  @Override
  public Val getReturnOp() {
    throw new RuntimeException("Synthetic nop statement is not a return statement");
  }

  @Override
  public boolean isFieldStore() {
    return false;
  }

  @Override
  public boolean isArrayStore() {
    return false;
  }

  @Override
  public boolean isArrayLoad() {
    return false;
  }

  @Override
  public boolean isFieldLoad() {
    return false;
  }

  @Override
  public boolean isIdentityStmt() {
    return false;
  }

  @Override
  public IInstanceFieldRef getFieldStore() {
    throw new RuntimeException("Synthetic nop statement is not a field store statement");
  }

  @Override
  public IInstanceFieldRef getFieldLoad() {
    throw new RuntimeException("Synthetic nop statement is not a field load statement");
  }

  @Override
  public boolean isStaticFieldLoad() {
    return false;
  }

  @Override
  public boolean isStaticFieldStore() {
    return false;
  }

  @Override
  public IStaticFieldRef getStaticField() {
    throw new RuntimeException("Synthetic nop statement has no static field");
  }

  @Override
  public boolean killAtIfStmt(Val fact, Statement successor) {
    return false;
  }

  @Override
  public Collection<Val> getPhiVals() {
    throw new RuntimeException("Synthetic nop statement is not a phi statement");
  }

  @Override
  public IArrayRef getArrayBase() {
    throw new RuntimeException("Synthetic nop statement has no array base");
  }

  /**
   * The line of the if statement for a branch, of the statement it precedes for a target, and the
   * method's first line for its entry.
   */
  @Override
  public int getLineNumber() {
    if (ifStatement != null) {
      return ifStatement.getLineNumber();
    }
    if (kind == Kind.TARGET) {
      return next.getLineNumber();
    }
    for (Statement statement : method.getControlFlowGraph().getStatements()) {
      if (!(statement instanceof SyntheticNopStatement) && statement.getLineNumber() > 0) {
        return statement.getLineNumber();
      }
    }
    return -1;
  }

  @Override
  public boolean isCatchStmt() {
    return false;
  }

  @Override
  public boolean equals(Object o) {
    if (!super.equals(o)) return false;
    SyntheticNopStatement that = (SyntheticNopStatement) o;
    return hashCode == that.hashCode
        && kind == that.kind
        && Objects.equals(ifStatement, that.ifStatement)
        && next.equals(that.next);
  }

  @Override
  public int hashCode() {
    return hashCode;
  }

  @Override
  public String toString() {
    return "nop";
  }
}
