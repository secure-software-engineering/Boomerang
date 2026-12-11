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
package test.cases.basic;

import boomerang.solver.Strategies;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import test.core.BoomerangTestRunnerInterceptor;
import test.core.QueryMethods;
import test.options.OptionAssertions;
import test.options.OptionsTestInterceptor;
import test.options.TestOptions;

/** Where the analysis enters and leaves a method that has no identity statements. */
public class StartPointTest {

  private static boolean flag;
  private static String field;

  @Test
  @ExtendWith(BoomerangTestRunnerInterceptor.class)
  public void callIsTheFirstStatementOfAStaticMethod() {
    Object alias = delegate();
    QueryMethods.queryFor(alias);
  }

  // the call is the first statement and has no predecessor: the backward analysis enters
  // allocate() only on the entry edge of the call
  private static Object delegate() {
    return allocate();
  }

  private static Object allocate() {
    return new BasicAlloc();
  }

  @Test
  @ExtendWith(OptionsTestInterceptor.class)
  @TestOptions(
      expectedAllocSites = {"storedByCaller"},
      staticFieldStrategy = Strategies.StaticFieldStrategy.FLOW_SENSITIVE)
  public void loopHeadIsTheFirstStatementOfAStaticMethod() {
    field = "storedByCaller";
    String alias = loadAfterLoop();
    OptionAssertions.queryFor(alias);
  }

  // the head of the loop is the first statement and has a predecessor, the end of the loop: the
  // backward analysis has to leave the method there, too, to find the store in the caller
  private static String loadAfterLoop() {
    while (flag) {
      flag = !flag;
    }
    return field;
  }
}
