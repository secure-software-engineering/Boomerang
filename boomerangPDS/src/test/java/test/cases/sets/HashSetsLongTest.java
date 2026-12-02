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
package test.cases.sets;

import java.util.HashSet;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import test.core.BoomerangTestRunnerInterceptor;
import test.core.QueryMethods;
import test.core.TestConfig;
import test.core.selfrunning.AllocatedObject;

@ExtendWith(BoomerangTestRunnerInterceptor.class)
@TestConfig(
    includedClasses = {
      "java.util.Set",
      "java.util.Collection",
      "java.util.Iterator",
      "java.util.Map",
      "java.util.AbstractMap",
      "java.util.AbstractCollection",
      "java.util.AbstractSet",
      "java.util.HashSet",
      "java.util.HashMap",
      "java.util.HashMap$Node",
      "java.util.HashMap$KeySet",
      "java.util.HashMap$HashIterator",
      "java.util.HashMap$KeyIterator"
    })
public class HashSetsLongTest {

  @Disabled(
      "Times out after more than five minutes, even with a single element: the element is a key"
          + " of the HashMap behind the set")
  @Test
  public void addAndRetrieve() {
    HashSet<Object> set = new HashSet<>();
    AllocatedObject alias = new AllocatedObject() {};
    AllocatedObject alias3 = new AllocatedObject() {};
    set.add(alias);
    set.add(alias3);
    Object alias2 = null;
    for (Object o : set) alias2 = o;
    Object ir = alias2;
    Object query2 = ir;
    QueryMethods.queryFor(query2);
  }
}
