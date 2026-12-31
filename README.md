# jdk-nullness

What can be null in the JDK, for compilers and other tools.

The class files of the JDK do not say it. [JSpecify's annotated JDK](https://github.com/jspecify/jdk) does, in its sources, and does not publish anything that a tool could download ([jspecify/jdk#178](https://github.com/jspecify/jdk/issues/178)). This repository parses those sources and publishes one JAR of 250 KB, for [Chord](https://github.com/chordjvm). It is meant to go away once there are official builds.

## The file

`jdk-nullness-<version>.jar` in the [releases](../../releases). The version is the day of the revision that it is made of. A workflow looks for something new once a week, and a file that was published never changes.

`nullness/<module>.astub` has declarations of Java, without bodies:

```java
package java.util;
@NullMarked interface Map<K, V> {
    @Nullable V get(@Nullable Object key);
    …
}
```

- A class that is `@NullMarked` has been gone through: what has no `@Nullable` in it is never null. Members without an annotation are not listed.
- Of any other class only what is listed is known.
- `@NullUnmarked` at a member says that nobody knows, though its class has been gone through.
- Types have the last part of their names. Bounds of type parameters are left out.

`SOURCE` says which revision it is made of.

## Making it

```bash
./make.sh work             # from the newest revision
./make.sh work <revision>  # from another one
```

It needs git and a JDK of 21 or newer. Nothing of the JDK is compiled. The same revision gives the same bytes, on any computer.

## License

The scripts and `JdkNullness.java` are under the [MIT license](LICENSE).

**The JAR is not.** It is made of the sources of the JDK and is under their license, the GNU General Public License, version 2, with the Classpath Exception. `LICENSE`, `ASSEMBLY_EXCEPTION` and `ADDITIONAL_LICENSE_INFO` are in it.

This is no project of JSpecify's or OpenJDK's.
