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
package test.cases.integers;

import java.math.BigInteger;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import test.TestingFramework;
import test.core.BoomerangTestRunnerInterceptor;
import test.core.QueryMethods;
import test.core.TestParameters;

@ExtendWith(BoomerangTestRunnerInterceptor.class)
public class IntTest {

  @Test
  @TestParameters(
      skipFramework = {TestingFramework.Framework.SOOT, TestingFramework.Framework.OPAL})
  public void simpleAssign() {
    int allocation = 1;
    QueryMethods.intQueryFor(allocation, "1");
  }

  @Test
  @TestParameters(skipFramework = TestingFramework.Framework.OPAL)
  public void simpleAssignBranched() {
    int allocation = 2;
    if (Math.random() > 0.5) {
      allocation = 1;
    }
    QueryMethods.intQueryFor(allocation, "1,2");
  }

  @Test
  @TestParameters(
      skipFramework = {TestingFramework.Framework.SOOT, TestingFramework.Framework.OPAL})
  public void simpleIntraAssign() {
    int allocation = 1;
    int y = allocation;
    QueryMethods.intQueryFor(y, "1");
  }

  @Test
  @TestParameters(skipFramework = TestingFramework.Framework.OPAL)
  public void simpleInterAssign() {
    int allocation = 1;
    int y = foo(allocation);
    QueryMethods.intQueryFor(y, "1");
  }

  @Test
  @TestParameters(skipFramework = TestingFramework.Framework.OPAL)
  public void returnDirect() {
    int allocation = getVal();
    QueryMethods.intQueryFor(allocation, "1");
  }

  @Test
  @TestParameters(skipFramework = TestingFramework.Framework.OPAL)
  public void returnInDirect() {
    int x = getValIndirect();
    QueryMethods.intQueryFor(x, "1");
  }

  private int getValIndirect() {
    int allocation = 1;
    return allocation;
  }

  private int getVal() {
    return 1;
  }

  private int foo(int x) {
    int y = x;
    return y;
  }

  @Test
  @TestParameters(
      skipFramework = {TestingFramework.Framework.SOOT_UP, TestingFramework.Framework.OPAL})
  public void wrappedType() {
    Integer integer = new Integer(1);
    int allocation = integer;
    QueryMethods.intQueryFor(allocation, "1");
  }

  @Disabled("The allocation site is the local passed to BigInteger.valueOf, not the constant")
  @Test
  public void wrappedTypeBigInteger() {
    BigInteger integer = BigInteger.valueOf(1);
    QueryMethods.intQueryFor(integer, "1L");
  }
}
