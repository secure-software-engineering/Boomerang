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
package test.cases.threading;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import test.TestingFramework;
import test.core.BoomerangTestRunnerInterceptor;
import test.core.QueryMethods;
import test.core.TestConfig;
import test.core.TestParameters;
import test.core.selfrunning.AllocatedObject;

@ExtendWith(BoomerangTestRunnerInterceptor.class)
// Since JDK 19, Thread keeps its Runnable in the nested Thread$FieldHolder. Runnable is needed
// to resolve the call op.run() in Thread#runWith to the anonymous Runnable classes
@TestConfig(
    includedClasses = {"java.lang.Thread", "java.lang.Thread$FieldHolder", "java.lang.Runnable"})
public class InnerClassWithThreadTest {

  private static ThreadingAlloc param;

  @Test
  @TestParameters(
      skipFramework = {TestingFramework.Framework.OPAL})
  public void runWithThreadStatic() {
    param = new ThreadingAlloc();
    Runnable r =
        new Runnable() {

          @Override
          public void run() {
            String cmd = System.getProperty("");
            // if(cmd!=null){
            // param = new Allocation();
            // }
            for (int i = 1; i < 3; i++) {
              Object t = param;
              Object a = t;
              QueryMethods.queryFor(a);
            }
          }
        };
    Thread t = new Thread(r);
    t.start();
  }

  @Test
  @TestParameters(
      skipFramework = {TestingFramework.Framework.OPAL})
  public void runWithThread() {
    final ThreadingAlloc u = new ThreadingAlloc();
    Runnable r =
        new Runnable() {

          @Override
          public void run() {
            // String cmd = System.getProperty("");
            // if(cmd!=null){
            // param = new Allocation();
            // }
            for (int i = 1; i < 3; i++) {
              QueryMethods.queryFor(u);
            }
          }
        };
    Thread t = new Thread(r);
    t.start();
  }

  @Test
  @TestParameters(
      skipFramework = {TestingFramework.Framework.OPAL})
  public void threadQuery() {
    for (int i = 1; i < 3; i++) {
      Thread t = new MyThread();
      t.start();
      QueryMethods.queryFor(t);
    }
  }

  private static class MyThread extends Thread implements AllocatedObject {}
}
