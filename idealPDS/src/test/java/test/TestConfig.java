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
package test;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface TestConfig {

  enum FlowFunctions {
    DEFAULT,
    CHAINING
  }

  Class<?> stateMachine();

  Class<?>[] includedClasses() default {};

  /** Like {@link #includedClasses()}, for classes that are not accessible, e.g. a$B */
  String[] includedClassNames() default {};

  Class<?>[] excludedClasses() default {};

  FlowFunctions flowFunctions() default FlowFunctions.DEFAULT;
}
