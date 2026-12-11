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
package boomerang.options;

import boomerang.scope.AllocVal;
import boomerang.scope.DeclaredMethod;
import boomerang.scope.Method;
import boomerang.scope.Statement;
import boomerang.scope.Val;
import boomerang.utils.MethodWrapper;
import java.util.List;
import java.util.Optional;

public class IntAndStringAllocationSite extends DefaultAllocationSite {

  private static final MethodWrapper BIG_INTEGER_VALUE_OF =
      new MethodWrapper(
          "java.math.BigInteger", "valueOf", "java.math.BigInteger", List.of("long"));

  @Override
  public Optional<AllocVal> getAllocationSite(Method method, Statement statement, Val fact) {
    if (!statement.isAssignStmt()) {
      return Optional.empty();
    }

    Val leftOp = statement.getLeftOp();
    Val rightOp = statement.getRightOp();
    if (!leftOp.equals(fact)) {
      return Optional.empty();
    }

    // Length expressions: var = arr.length
    if (rightOp.isLengthExpr()) {
      return Optional.of(new AllocVal(leftOp, statement, rightOp));
    }

    // BigInteger.valueOf(x) -> allocation site is x
    if (statement.containsInvokeExpr()) {
      DeclaredMethod declaredMethod = statement.getInvokeExpr().getDeclaredMethod();

      if (declaredMethod.toMethodWrapper().equals(BIG_INTEGER_VALUE_OF)) {
        Val arg = constantValueOf(method, statement.getInvokeExpr().getArg(0));
        return Optional.of(new AllocVal(leftOp, statement, arg));
      }
    }

    return super.getAllocationSite(method, statement, fact);
  }

  /**
   * Returns the constant that a local is assigned to, if the method assigns exactly one constant
   * to it. Some front ends (e.g. Soot with Boomerang's pre-transformer and Opal) move constant
   * arguments into locals.
   */
  private static Val constantValueOf(Method method, Val val) {
    if (!val.isLocal()) {
      return val;
    }
    Val constant = null;
    for (Statement s : method.getStatements()) {
      if (s.isAssignStmt() && s.getLeftOp().equals(val)) {
        if (constant != null || !s.getRightOp().isConstant()) {
          return val;
        }
        constant = s.getRightOp();
      }
    }
    return constant != null ? constant : val;
  }
}
