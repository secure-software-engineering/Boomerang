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
import test.core.selfrunning.NoAllocatedObject;

/**
 * A callee that assigns a new value to one of its parameters does not change the caller's argument:
 * Java passes references by value. The reassignments sit on a branch, so that both the passed value
 * and the new one reach a common use and the local splitter cannot separate them.
 */
@ExtendWith(BoomerangTestRunnerInterceptor.class)
public class ParameterReassignmentTest {

  public static class NoAllocation implements NoAllocatedObject {}

  @Test
  public void reassignedOnBranch() {
    Object argument = new BasicAlloc();
    reassignOnBranch(argument);
    QueryMethods.queryFor(argument);
  }

  private static void reassignOnBranch(Object parameter) {
    if (Math.random() > 0.5) {
      parameter = new NoAllocation();
    }
    consume(parameter);
  }

  @Test
  public void reassignedInLoop() {
    Object argument = new BasicAlloc();
    reassignInLoop(argument);
    QueryMethods.queryFor(argument);
  }

  private static void reassignInLoop(Object parameter) {
    while (Math.random() > 0.5) {
      consume(parameter);
      parameter = new NoAllocation();
    }
  }

  @Test
  public void reassignedToOtherParameter() {
    Object argument = new BasicAlloc();
    Object other = new NoAllocation();
    reassignToOther(argument, other);
    QueryMethods.queryFor(argument);
  }

  private static void reassignToOther(Object parameter, Object other) {
    if (Math.random() > 0.5) {
      parameter = other;
    }
    consume(parameter);
  }

  @Test
  public void reassignedInstanceMethodParameter() {
    Object argument = new BasicAlloc();
    new ParameterReassignmentTest().reassignInInstanceMethod(argument);
    QueryMethods.queryFor(argument);
  }

  private void reassignInInstanceMethod(Object parameter) {
    if (Math.random() > 0.5) {
      parameter = new NoAllocation();
    }
    consume(parameter);
  }

  @Test
  public void reassignedParameterIsReturned() {
    // The callee returns the passed object if the branch is not taken and the new one if it is,
    // so both must be found: the reassignment must not cut off the passed object's flow
    Object argument = new BasicAlloc();
    Object returned = reassignAndReturn(argument);
    QueryMethods.queryFor(returned);
  }

  private static Object reassignAndReturn(Object parameter) {
    if (Math.random() > 0.5) {
      parameter = new BasicAlloc();
    }
    return parameter;
  }

  /*
   * The callee cannot change which object the caller's argument points to, but it can change that
   * object. Field accesses on the parameter while it still points to the passed object reach the
   * caller's object, also when the parameter is reassigned on another path.
   */

  public static class Holder {
    Object field;
  }

  @Test
  public void storeBeforeReassignment() {
    Holder argument = new Holder();
    storeThenReassign(argument);
    QueryMethods.queryFor(argument.field);
  }

  private static void storeThenReassign(Holder parameter) {
    parameter.field = new BasicAlloc();
    if (Math.random() > 0.5) {
      parameter = new Holder();
    }
    consume(parameter);
  }

  @Test
  public void storeBeforeUnconditionalReassignment() {
    // After the reassignment no variable holds the passed object, but the store reached it
    Holder argument = new Holder();
    storeThenReassignUnconditionally(argument);
    QueryMethods.queryFor(argument.field);
  }

  private static void storeThenReassignUnconditionally(Holder parameter) {
    parameter.field = new BasicAlloc();
    parameter = new Holder();
    consume(parameter);
  }

  @Test
  public void storeBeforeUnusedReassignment() {
    Holder argument = new Holder();
    storeThenReassignUnused(argument);
    QueryMethods.queryFor(argument.field);
  }

  private static void storeThenReassignUnused(Holder parameter) {
    parameter.field = new BasicAlloc();
    parameter = new Holder();
  }

  @Test
  public void storeAfterReassignmentOnBranch() {
    // If the branch is not taken, the store writes into the caller's object
    Holder argument = new Holder();
    reassignThenStore(argument);
    QueryMethods.queryFor(argument.field);
  }

  private static void reassignThenStore(Holder parameter) {
    if (Math.random() > 0.5) {
      parameter = new Holder();
    }
    parameter.field = new BasicAlloc();
  }

  @Test
  public void storeIntoNewObjectOnly() {
    // The store only writes into the callee's new object, so the caller's field is unchanged
    Holder argument = new Holder();
    argument.field = new BasicAlloc();
    reassignAndStoreIntoNew(argument);
    QueryMethods.queryFor(argument.field);
  }

  private static void reassignAndStoreIntoNew(Holder parameter) {
    if (Math.random() > 0.5) {
      parameter = new Holder();
      parameter.field = new NoAllocation();
    }
    consume(parameter);
  }

  @Test
  public void loadAfterReassignmentOnBranch() {
    // If the branch is not taken, the load reads the caller's object
    Holder argument = new Holder();
    argument.field = new BasicAlloc();
    reassignThenLoad(argument);
  }

  private static void reassignThenLoad(Holder parameter) {
    if (Math.random() > 0.5) {
      parameter = new Holder();
    }
    Object loaded = parameter.field;
    QueryMethods.queryFor(loaded);
  }

  private static void consume(Object o) {}
}
