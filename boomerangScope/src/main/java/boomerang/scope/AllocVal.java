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

import boomerang.scope.ControlFlowGraph.Edge;
import java.util.Objects;

public class AllocVal extends Val {

  private final Val delegate;
  private final Statement allocStatement;
  private final Val allocationVal;
  private final int hashCode;

  public AllocVal(Val delegate, Statement allocStatement, Val allocationVal) {
    this.delegate = delegate;
    this.allocStatement = allocStatement;
    this.allocationVal = allocationVal;
    this.hashCode = Objects.hash(super.hashCode(), delegate, allocStatement, allocationVal);
  }

  public Val getDelegate() {
    return delegate;
  }

  public Statement getAllocStatement() {
    return allocStatement;
  }

  public Val getAllocVal() {
    return allocationVal;
  }

  @Override
  public Type getType() {
    return delegate.getType();
  }

  @Override
  public Method m() {
    return delegate.m();
  }

  @Override
  public boolean isStatic() {
    return delegate.isStatic();
  }

  @Override
  public boolean isNewExpr() {
    return delegate.isNewExpr();
  }

  @Override
  public Type getNewExprType() {
    return delegate.getNewExprType();
  }

  @Override
  public boolean isUnbalanced() {
    return delegate.isUnbalanced();
  }

  @Override
  public Val asUnbalanced(Edge stmt) {
    return delegate.asUnbalanced(stmt);
  }

  @Override
  public boolean isLocal() {
    return delegate.isLocal();
  }

  @Override
  public boolean isThisLocal() {
    return delegate.isThisLocal();
  }

  @Override
  public boolean isReturnLocal() {
    return delegate.isReturnLocal();
  }

  @Override
  public boolean isParameterLocal(int i) {
    return delegate.isParameterLocal(i);
  }

  @Override
  public boolean mapsToArgumentAtStart(int i) {
    return delegate.mapsToArgumentAtStart(i);
  }

  @Override
  public boolean mapsToArgumentAtExit(int i) {
    return delegate.mapsToArgumentAtExit(i);
  }

  @Override
  public boolean isArrayAllocationVal() {
    return delegate.isArrayAllocationVal();
  }

  @Override
  public Val getArrayAllocationSize() {
    return delegate.getArrayAllocationSize();
  }

  @Override
  public boolean isCast() {
    return delegate.isCast();
  }

  @Override
  public Val getCastOp() {
    return delegate.getCastOp();
  }

  @Override
  public boolean isArrayRef() {
    return delegate.isArrayRef();
  }

  @Override
  public boolean isInstanceOfExpr() {
    return delegate.isInstanceOfExpr();
  }

  @Override
  public Val getInstanceOfOp() {
    return delegate.getInstanceOfOp();
  }

  @Override
  public boolean isLengthExpr() {
    return delegate.isLengthExpr();
  }

  @Override
  public Val getLengthOp() {
    return delegate.getLengthOp();
  }

  @Override
  public Val withNewMethod(Method callee) {
    return delegate.withNewMethod(callee);
  }

  @Override
  public Val withSecondVal(Val leftOp) {
    return delegate.withSecondVal(leftOp);
  }

  @Override
  public IArrayRef getArrayBase() {
    return delegate.getArrayBase();
  }

  @Override
  public boolean isIntConstant() {
    return allocationVal.isIntConstant();
  }

  @Override
  public int getIntValue() {
    return allocationVal.getIntValue();
  }

  @Override
  public boolean isLongConstant() {
    return allocationVal.isLongConstant();
  }

  @Override
  public long getLongValue() {
    return allocationVal.getLongValue();
  }

  @Override
  public boolean isFloatConstant() {
    return allocationVal.isLongConstant();
  }

  @Override
  public float getFloatValue() {
    return allocationVal.getFloatValue();
  }

  @Override
  public boolean isDoubleConstant() {
    return allocationVal.isDoubleConstant();
  }

  @Override
  public double getDoubleValue() {
    return allocationVal.getDoubleValue();
  }

  @Override
  public boolean isNull() {
    return allocationVal.isNull();
  }

  @Override
  public boolean isStringConstant() {
    return allocationVal.isStringConstant();
  }

  @Override
  public String getStringValue() {
    return allocationVal.getStringValue();
  }

  @Override
  public boolean isClassConstant() {
    return allocationVal.isClassConstant();
  }

  @Override
  public Type getClassConstantType() {
    return allocationVal.getClassConstantType();
  }

  @Override
  public String getVariableName() {
    return delegate.getVariableName();
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) return true;
    if (o == null || getClass() != o.getClass()) return false;
    AllocVal allocVal = (AllocVal) o;
    if (hashCode != allocVal.hashCode) return false;
    if (!super.equals(o)) return false;
    return Objects.equals(delegate, allocVal.getDelegate())
        && Objects.equals(allocStatement, allocVal.getAllocStatement())
        && Objects.equals(allocationVal, allocVal.getAllocVal());
  }

  @Override
  public int hashCode() {
    return hashCode;
  }

  @Override
  public String toString() {
    return "AllocVal{"
        + "delegate: "
        + delegate
        + ", allocStatement: "
        + allocStatement
        + ", allocationVal: "
        + allocationVal
        + "}";
  }
}
