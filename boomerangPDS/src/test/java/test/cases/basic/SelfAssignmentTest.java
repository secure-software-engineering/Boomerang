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

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import test.core.BoomerangTestRunnerInterceptor;
import test.core.QueryMethods;

/** A self-assignment x = x leaves x unchanged, so the facts on x must survive it. */
@ExtendWith(BoomerangTestRunnerInterceptor.class)
public class SelfAssignmentTest {

  public static class Holder {
    Object field;
  }

  @Test
  public void localSelfAssignment() {
    Object local = new BasicAlloc();
    local = local;
    QueryMethods.queryFor(local);
  }

  @Test
  public void parameterSelfAssignment() {
    Holder argument = new Holder();
    selfAssignThenStore(argument);
    QueryMethods.queryFor(argument.field);
  }

  private static void selfAssignThenStore(Holder parameter) {
    parameter = parameter;
    // Storing through an alias, the store is only found forward from the passed object
    Holder alias = parameter;
    alias.field = new BasicAlloc();
  }
}
