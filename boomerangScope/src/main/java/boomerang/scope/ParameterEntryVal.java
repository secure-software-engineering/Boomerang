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

import java.util.Objects;

/**
 * The value a method's parameter was passed with, as a fact that no statement defines or kills.
 *
 * <p>A fact on a parameter local is mapped back to the call site's argument when it leaves the
 * method. That is only right while the local still holds the passed value: if the method assigns to
 * the parameter, the local may hold another object at the exit, and the passed object may be held
 * by no local at all. For such a parameter, the analysis tracks the passed object as this value
 * next to the local, and only this value is mapped back to the argument.
 */
public class ParameterEntryVal extends Val {

  private final int index;
  private final Val parameter;
  private final int hashCode;

  public ParameterEntryVal(Method method, int index) {
    super(method);
    this.index = index;
    this.parameter = method.getParameterLocal(index);
    this.hashCode = Objects.hash(super.hashCode(), index);
  }

  public int getIndex() {
    return index;
  }

  @Override
  public boolean isParameterLocal(int i) {
    return false;
  }

  // Holds the passed object throughout the method, as no statement assigns to it

  @Override
  public boolean mapsToArgumentAtStart(int i) {
    return index == i;
  }

  @Override
  public boolean mapsToArgumentAtExit(int i) {
    return index == i;
  }

  @Override
  public Type getType() {
    return parameter.getType();
  }

  @Override
  public boolean isStatic() {
    return false;
  }

  @Override
  public boolean isNewExpr() {
    return false;
  }

  @Override
  public Type getNewExprType() {
    throw new RuntimeException("A parameter's entry value is not a new expression");
  }

  @Override
  public Val asUnbalanced(ControlFlowGraph.Edge stmt) {
    return this;
  }

  @Override
  public boolean isLocal() {
    return true;
  }

  @Override
  public boolean isArrayAllocationVal() {
    return false;
  }

  @Override
  public Val getArrayAllocationSize() {
    throw new RuntimeException("A parameter's entry value is not an array allocation");
  }

  @Override
  public boolean isCast() {
    return false;
  }

  @Override
  public Val getCastOp() {
    throw new RuntimeException("A parameter's entry value is not a cast");
  }

  @Override
  public boolean isArrayRef() {
    return false;
  }

  @Override
  public boolean isInstanceOfExpr() {
    return false;
  }

  @Override
  public Val getInstanceOfOp() {
    throw new RuntimeException("A parameter's entry value is not an instanceof expression");
  }

  @Override
  public boolean isLengthExpr() {
    return false;
  }

  @Override
  public Val getLengthOp() {
    throw new RuntimeException("A parameter's entry value is not a length expression");
  }

  @Override
  public IArrayRef getArrayBase() {
    throw new RuntimeException("A parameter's entry value is not an array reference");
  }

  @Override
  public boolean isIntConstant() {
    return false;
  }

  @Override
  public int getIntValue() {
    throw new RuntimeException("A parameter's entry value is not a constant");
  }

  @Override
  public boolean isLongConstant() {
    return false;
  }

  @Override
  public long getLongValue() {
    throw new RuntimeException("A parameter's entry value is not a constant");
  }

  @Override
  public boolean isFloatConstant() {
    return false;
  }

  @Override
  public float getFloatValue() {
    throw new RuntimeException("A parameter's entry value is not a constant");
  }

  @Override
  public boolean isDoubleConstant() {
    return false;
  }

  @Override
  public double getDoubleValue() {
    throw new RuntimeException("A parameter's entry value is not a constant");
  }

  @Override
  public boolean isNull() {
    return false;
  }

  @Override
  public boolean isStringConstant() {
    return false;
  }

  @Override
  public String getStringValue() {
    throw new RuntimeException("A parameter's entry value is not a constant");
  }

  @Override
  public boolean isClassConstant() {
    return false;
  }

  @Override
  public Type getClassConstantType() {
    throw new RuntimeException("A parameter's entry value is not a constant");
  }

  @Override
  public Val withNewMethod(Method callee) {
    throw new RuntimeException("A parameter's entry value belongs to its method");
  }

  @Override
  public String getVariableName() {
    return parameter.getVariableName() + "@entry";
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) return true;
    if (o == null || getClass() != o.getClass()) return false;
    ParameterEntryVal other = (ParameterEntryVal) o;
    return hashCode == other.hashCode && index == other.index && super.equals(o);
  }

  @Override
  public int hashCode() {
    return hashCode;
  }

  @Override
  public String toString() {
    return getVariableName();
  }
}
