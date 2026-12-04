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
package test.setup;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.net.URI;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.apache.commons.io.file.SimplePathVisitor;

public class TestSetupUtils {

  public static final String APP_CLASSES = "app_classes";
  public static final String JDK_CLASSES = "jdk_classes";

  private TestSetupUtils() {}

  /**
   * Copy the class files from the same package as the test class to a new directory {@link
   * #APP_CLASSES}, replacing its previous content. Thereby, ignore all classes from the excluded list and all classes that the
   * test class does not reach through the class references in the class files. The other test
   * classes of the package would add call graph edges to their methods, e.g. CHA resolves
   * Iterator#next to the iterators of all test classes.
   *
   * @param classpath the path that contains the test class files
   * @param testClassName the current test class
   * @param excludeList list that contains class names that should not be copied
   * @return the path to the created directory with the class files
   */
  public static Path loadTestClasses(
      String classpath, String testClassName, Collection<String> excludeList) {
    Path path = Path.of(classpath);

    try (Stream<Path> stream = Files.walk(path)) {
      Path outputDir = Paths.get(APP_CLASSES);
      // A run that ended before cleaning up leaves its class files, e.g. excluded classes, behind
      deleteDirectory(APP_CLASSES);
      Files.createDirectories(outputDir);

      Stream<File> classPathFiles = stream.filter(Files::isRegularFile).map(Path::toFile);

      // Filter for excluded classes. Additionally, exclude all classes from different packages
      // because CHA would add edges to methods from those test classes
      String packageName = testClassName.substring(0, testClassName.lastIndexOf("."));
      Map<String, File> candidates = new HashMap<>();
      classPathFiles
          .filter(c -> !isExcludedFile(c, classpath, packageName, excludeList))
          .forEach(c -> candidates.put(className(c, classpath), c));

      reachableClasses(testClassName, candidates).forEach(
          f -> {
            Path relativePath = path.relativize(f.toPath());
            Path targetPath = outputDir.resolve(relativePath.toString());

            try {
              Files.createDirectories(targetPath.getParent());
              Files.copy(f.toPath(), targetPath, StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException e) {
              throw new RuntimeException(
                  "Could not copy file to target directory: " + e.getMessage());
            }
          });

      return outputDir;
    } catch (IOException e) {
      throw new RuntimeException("Could not read classpath: " + e.getMessage());
    }
  }

  private static boolean isExcludedFile(
      File file, String classpath, String packageName, Collection<String> excludeList) {
    String formattedPath = className(file, classpath);
    return !formattedPath.startsWith(packageName) || excludeList.contains(formattedPath);
  }

  /** The fully qualified name of the class in {@code file}, e.g. a.b.C$D */
  private static String className(File file, String classpath) {
    // Remove the classpath and the .class ending
    String path = file.getPath().replace("/", ".").replace("\\", ".");
    String formattedClassPath = classpath.replace("/", ".").replace("\\", ".");
    return path.replace(formattedClassPath, "").replace(".class", "").substring(1);
  }

  /**
   * The candidate class files that the test class and its nested classes reach through the class
   * names in their constant pools. Names in strings count too, so classes loaded by reflection
   * stay.
   */
  private static Collection<File> reachableClasses(
      String testClassName, Map<String, File> candidates) {
    Set<String> reached = new HashSet<>();
    Deque<String> worklist = new ArrayDeque<>();
    for (String name : candidates.keySet()) {
      if (name.equals(testClassName) || name.startsWith(testClassName + "$")) {
        worklist.add(name);
      }
    }
    while (!worklist.isEmpty()) {
      String name = worklist.poll();
      if (!reached.add(name)) {
        continue;
      }
      for (String referenced : referencedNames(candidates.get(name))) {
        if (candidates.containsKey(referenced) && !reached.contains(referenced)) {
          worklist.add(referenced);
        }
      }
    }
    List<File> files = new ArrayList<>();
    reached.forEach(name -> files.add(candidates.get(name)));
    return files;
  }

  private static final Pattern DESCRIPTOR_CLASS = Pattern.compile("L([^;<>]+)[;<]");

  /** The class names in the UTF-8 entries of the constant pool, in the form a.b.C$D */
  private static Set<String> referencedNames(File classFile) {
    Set<String> names = new HashSet<>();
    try (DataInputStream in =
        new DataInputStream(new BufferedInputStream(new FileInputStream(classFile)))) {
      in.readInt(); // magic
      in.readUnsignedShort(); // minor version
      in.readUnsignedShort(); // major version
      int count = in.readUnsignedShort();
      for (int i = 1; i < count; i++) {
        int tag = in.readUnsignedByte();
        switch (tag) {
          case 1: // Utf8: class names, descriptors, signatures and strings
            String utf8 = in.readUTF();
            names.add(utf8.replace('/', '.'));
            Matcher matcher = DESCRIPTOR_CLASS.matcher(utf8);
            while (matcher.find()) {
              names.add(matcher.group(1).replace('/', '.'));
            }
            break;
          case 7: // Class
          case 8: // String
          case 16: // MethodType
          case 19: // Module
          case 20: // Package
            in.skipBytes(2);
            break;
          case 15: // MethodHandle
            in.skipBytes(3);
            break;
          case 3: // Integer
          case 4: // Float
          case 9: // Fieldref
          case 10: // Methodref
          case 11: // InterfaceMethodref
          case 12: // NameAndType
          case 17: // Dynamic
          case 18: // InvokeDynamic
            in.skipBytes(4);
            break;
          case 5: // Long
          case 6: // Double
            in.skipBytes(8);
            i++; // takes two entries
            break;
          default:
            throw new IOException("Unknown constant pool tag " + tag + " in " + classFile);
        }
      }
    } catch (IOException e) {
      throw new RuntimeException("Could not read class file " + classFile + ": " + e.getMessage());
    }
    return names;
  }

  /**
   * Load the JDK classes from the include list and store them in the directory {@link
   * #JDK_CLASSES}, replacing its previous content. Classes that the running JDK does not
   * contain are skipped.
   *
   * @param includeList the classes to load from the JDK
   * @return the path to directory that contains the loaded class files
   */
  public static Path loadJDKFiles(Collection<String> includeList) {
    try (FileSystem fs =
        FileSystems.newFileSystem(URI.create("jrt:/"), java.util.Collections.emptyMap())) {
      Path outputDir = Paths.get(JDK_CLASSES);
      deleteDirectory(JDK_CLASSES);
      Files.createDirectories(outputDir);

      for (String className : includeList) {
        Path rootPath = fs.getPath("/modules/java.base/");
        String pathInJrt = rootPath + "/" + className.replace('.', '/') + ".class";
        Path jrtPath = fs.getPath(pathInJrt);
        if (!Files.exists(jrtPath)) {
          // Not part of the running JDK, e.g. java.util.SequencedMap before JDK 21
          continue;
        }

        Path relativePath = rootPath.relativize(jrtPath);
        Path targetPath = outputDir.resolve(relativePath.toString());

        try {
          Files.createDirectories(targetPath.getParent());
          Files.copy(jrtPath, targetPath, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
          throw new RuntimeException("Could not copy file to target directory: " + e.getMessage());
        }
      }

      return outputDir;
    } catch (IOException e) {
      throw new RuntimeException("Could not read classes from JDK: " + e.getMessage());
    }
  }

  /**
   * Transform all files in a directory into an array.
   *
   * @param directory the directory containing the files
   * @return the array containing all files within the directory
   */
  public static File[] getFilesInDirectory(Path directory) {
    try (Stream<Path> stream = Files.walk(directory)) {
      return stream.filter(Files::isRegularFile).map(Path::toFile).toArray(File[]::new);
    } catch (IOException e) {
      throw new RuntimeException("Could not walk directory: " + e.getMessage());
    }
  }

  /**
   * Delete all files within a directory and the directory itself.
   *
   * @param directory the directory to be deleted
   */
  public static void deleteDirectory(String directory) {
    Path dir = Paths.get(directory);

    if (!dir.toFile().exists()) {
      return;
    }

    try {
      Files.walkFileTree(
          dir,
          new SimplePathVisitor() {
            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs)
                throws IOException {
              Files.delete(file);
              return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult postVisitDirectory(Path dir, IOException exc)
                throws IOException {
              Files.delete(dir);
              return FileVisitResult.CONTINUE;
            }
          });
    } catch (IOException e) {
      throw new RuntimeException("Could not delete directory: " + e);
    }
  }
}
