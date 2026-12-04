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
package test.cases.fields;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import test.core.BoomerangTestRunnerInterceptor;
import test.core.QueryMethods;

/**
 * The queried object is stored through an alias, after the object holding it has been stored
 * itself. A backward query finds the holder's allocation with fields left on its access path, and
 * has to continue at the aliased stores.
 */
@ExtendWith(BoomerangTestRunnerInterceptor.class)
public class LateAliasedStoreTest {

  static class Outer {
    Middle middle;
    Inner[] inners;
  }

  static class Middle {
    Inner inner;
  }

  static class Inner {
    Object value;
  }

  static class Table {
    Inner[] table;

    Inner[] resize() {
      Inner[] t = new Inner[16];
      table = t;
      return t;
    }

    void put(Object value) {
      Inner[] tab;
      if ((tab = table) == null) {
        tab = resize();
      }
      Inner inner = new Inner();
      inner.value = value;
      tab[0] = inner;
    }

    Object get() {
      Inner[] tab = table;
      Inner inner = tab[0];
      return inner.value;
    }
  }

  @Test
  public void innerStoredAfterMiddle() {
    Outer outer = new Outer();
    Middle middle = new Middle();
    outer.middle = middle;
    Inner inner = new Inner();
    inner.value = new FieldAlloc();
    middle.inner = inner;
    Middle m = outer.middle;
    Inner i = m.inner;
    Object query = i.value;
    QueryMethods.queryFor(query);
  }

  @Test
  public void valueStoredLast() {
    Outer outer = new Outer();
    Middle middle = new Middle();
    Inner inner = new Inner();
    outer.middle = middle;
    middle.inner = inner;
    inner.value = new FieldAlloc();
    Middle m = outer.middle;
    Inner i = m.inner;
    Object query = i.value;
    QueryMethods.queryFor(query);
  }

  @Test
  public void arrayElementStoredAfterArray() {
    Outer outer = new Outer();
    Inner[] inners = new Inner[1];
    outer.inners = inners;
    Inner inner = new Inner();
    inner.value = new FieldAlloc();
    inners[0] = inner;
    Inner[] is = outer.inners;
    Inner i = is[0];
    Object query = i.value;
    QueryMethods.queryFor(query);
  }

  @Test
  public void arrayElementOfMiddle() {
    Middle[] middles = new Middle[1];
    Middle middle = new Middle();
    middles[0] = middle;
    Inner inner = new Inner();
    inner.value = new FieldAlloc();
    middle.inner = inner;
    Middle m = middles[0];
    Inner i = m.inner;
    Object query = i.value;
    QueryMethods.queryFor(query);
  }

  @Test
  public void lazilyCreatedTable() {
    Table table = new Table();
    table.put(new FieldAlloc());
    Object query = table.get();
    QueryMethods.queryFor(query);
  }
}
