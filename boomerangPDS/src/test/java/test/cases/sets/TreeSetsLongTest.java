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
import java.util.Set;
import java.util.TreeSet;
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
      "java.util.SortedSet",
      "java.util.NavigableSet",
      "java.util.Collection",
      "java.util.Iterator",
      "java.util.AbstractCollection",
      "java.util.AbstractSet",
      "java.util.TreeSet",
      "java.util.SequencedMap",
      "java.util.SequencedSet",
      "java.util.SequencedCollection",
      "java.util.Map",
      "java.util.SortedMap",
      "java.util.NavigableMap",
      "java.util.AbstractMap",
      "java.util.TreeMap",
      "java.util.TreeMap$Entry",
      "java.util.TreeMap$KeySet",
      "java.util.TreeMap$KeyIterator",
      "java.util.TreeMap$PrivateEntryIterator",
      "java.util.HashSet",
      "java.util.HashMap",
      "java.util.HashMap$Node"
    })
public class TreeSetsLongTest {

  @Test
  public void addAndRetrieve() {
    Set<Object> set = new TreeSet<>();
    Alloc alias = new Alloc();
    set.add(alias);
    alias = new Alloc();
    set.add(alias);

    Object alias2 = null;
    for (Object o : set) alias2 = o;
    Object ir = alias2;
    Object query2 = ir;
    Set<Object> set2 = new TreeSet<>();
    Object alias1 = new Element();
    set2.add(alias1);
    alias1 = new Element();
    set2.add(alias1);
    alias1 = new Element();
    QueryMethods.queryFor(query2);
    otherMap();
    otherMap2();
    hashMap();
  }

  private void hashMap() {
    HashSet<Object> map = new HashSet<>();
    map.add(new Object());
    map = new HashSet<>();
    map.add(new Object());
    map = new HashSet<>();
    map.add(new Object());
    map = new HashSet<>();
    map.add(new Object());
    map = new HashSet<>();
    map.add(new Object());
    map = new HashSet<>();
    map.add(new Object());
    map = new HashSet<>();
    map.add(new Object());
    map = new HashSet<>();
    map.add(new Object());
    map = new HashSet<>();
    map.add(new Object());
    map = new HashSet<>();
    map.add(new Object());
    map = new HashSet<>();
    map.add(new Object());
    map = new HashSet<>();
    map.add(new Object());
    map = new HashSet<>();
    map.add(new Object());
    map = new HashSet<>();
    map.add(new Object());
    map = new HashSet<>();
    map.add(new Object());
  }

  private void otherMap2() {
    Set<Object> set = new TreeSet<>();
    Object alias = new Element();
    set.add(alias);
    alias = new Element();
    set.add(alias);
    alias = new Element();
    set.add(alias);
    alias = new Element();
    set.add(alias);
    alias = new Element();
    set.add(alias);

    Object alias2 = null;
    for (Object o : set) alias2 = o;
  }

  private void otherMap() {
    Set<Object> set = new TreeSet<>();
    Object alias = new Element();
    set.add(alias);
    alias = new Element();
    set.add(alias);
    alias = new Element();
    set.add(alias);
    alias = new Element();
    set.add(alias);
    alias = new Element();
    set.add(alias);

    Object alias2 = null;
    for (Object o : set) alias2 = o;
  }

  /** {@link TreeSet} casts its elements to {@link Comparable}; order them by identity. */
  private static class Element implements Comparable<Element> {
    @Override
    public int compareTo(Element other) {
      return Integer.compare(System.identityHashCode(this), System.identityHashCode(other));
    }
  }

  private static class Alloc extends Element implements AllocatedObject {}
}
