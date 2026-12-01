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
package boomerang.scope.test.targets;

public class StartPointTarget {

  public static boolean flag;

  /** Its exception handler is a head of the graph, but not a start point of the method. */
  public int methodWithHandler(int divisor) {
    try {
      return 10 / divisor;
    } catch (ArithmeticException e) {
      return -1;
    }
  }

  /** No identity statements: the first statement is the call. */
  public static int delegate() {
    return compute();
  }

  private static int compute() {
    return 42;
  }

  /** The first statement is the head of the loop. */
  public static void loopAtStart() {
    while (flag) {
      flag = !flag;
    }
  }

  /** Both branches of the if statement lead to the return statement. */
  public static void emptyBranch(int x) {
    if (x > 0) {}
  }

  /** The call is reached from the if statement and from the end of the then branch. */
  public static int joinBeforeCall(int x) {
    if (x > 0) {
      flag = !flag;
    }
    return compute();
  }
}
