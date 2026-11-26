# LockDrop

Password-based AES-256 file encryption desktop app in Java (Swing + FlatLaf).

<p align="center">
  <img src="docs/screenshots/lockdrop-light.png" alt="LockDrop in light mode, ready to encrypt a PDF with a strong password" width="49%">
  <img src="docs/screenshots/lockdrop-dark.png" alt="LockDrop in dark mode, ready to decrypt the encrypted PDF" width="49%">
</p>
<p align="center"><em>Light mode: encrypting a file. Dark mode: decrypting it (Decrypt was picked automatically).</em></p>

LockDrop is a small desktop app that locks any file with a password and unlocks it again.
It uses AES-256-GCM encryption with a PBKDF2 password key, built only on the
cryptography that ships with Java (`javax.crypto`).

This is a **learning project**. Read [Limitations](#limitations) before using it
for anything important.

## Download

1. Download **`lockdrop-1.0.0.jar`** from the [Releases page](https://github.com/AaryaP-19/lockdrop/releases).
2. You need **Java 11 or newer**. Check with `java -version`; if Java is missing, install a
   free one such as [Eclipse Temurin](https://adoptium.net).
3. Open a terminal in the folder where you saved the jar and run:

   ```
   java -jar lockdrop-1.0.0.jar
   ```

On Windows you can also double-click the jar; if that doesn't work, see
[Double-clicking the jar](#double-clicking-the-jar-windows).

## What it does

- **Encrypt** any file (documents, photos, archives, empty files, files over 2 GB) into a `.enc` file.
  Memory use stays flat: a 2.2 GB file was encrypted and decrypted with Java limited to 64 MB.
- **Decrypt** a `.enc` file back to the original, byte for byte.
- Drag a file onto the window or click to browse. The app looks at the file and picks
  Encrypt or Decrypt for you; you can still switch.
- A wrong password, or a file that was changed in any way, is always detected and reported:
  *"Wrong password, or the file has been changed or damaged."* You never get a garbage file.
- The window stays responsive during long operations, shows progress, and can be cancelled.
- Light and dark themes.

## Requirements

- **Java 11 or newer.** To only run the jar, a Java runtime (JRE) is enough; to build from
  source you need a JDK (11 or newer, e.g. Temurin 17).
- Nothing else. Maven is downloaded automatically by the Maven Wrapper (`mvnw`).

## Build and run from the command line

Get the code:

```sh
git clone https://github.com/AaryaP-19/lockdrop.git
cd lockdrop
```

Then build and run from the `lockdrop` folder:

```bat
:: Windows (Command Prompt or PowerShell)
mvnw.cmd clean package
java -jar target\lockdrop-1.0.0.jar
```

```sh
# macOS / Linux
./mvnw clean package
java -jar target/lockdrop-1.0.0.jar
```

`clean package` compiles the code, runs all tests, and builds **one self-contained jar** at
`target/lockdrop-1.0.0.jar` (it includes FlatLaf, so it needs no other files). You can
copy that jar anywhere.

Run only the tests with `mvnw.cmd test` (Windows) or `./mvnw test`.

> The first build downloads Maven and the libraries into your user folder (`~/.m2`), so it
> needs internet and takes a minute. Later builds are fast and work offline.

### Double-clicking the jar (Windows)

Double-clicking works once `.jar` files are linked to Java. If double-clicking does nothing or
asks which app to use: right-click the jar, choose **Open with**, then
**Choose another app**, then **More apps**, then **Look for another app on this PC**, and select
`javaw.exe` in the `bin` folder of your Java installation (for example
`C:\Program Files\Java\jdk-17\bin\javaw.exe`), with **Always use this app** ticked.
(`javaw` is the Java launcher that doesn't open a console window.)

## Build and run in VS Code

1. Install the **Extension Pack for Java** (Microsoft) if you haven't already.
2. **File > Open Folder...** and select this project folder. VS Code detects `pom.xml` and
   imports the project as Maven.
3. Open `src/main/java/in/aarya/encryptor/App.java` and click **Run** above `main`.
4. Tests: open the **Testing** panel (flask icon) and click "Run Tests".

If VS Code shows errors like *"The declared package ... does not match the expected
package src.main.java..."* (this happens if VS Code saw the folder before it had a `pom.xml`), open
the Command Palette (`Ctrl+Shift+P`) and run **Java: Clean Java Language Server Workspace**,
then choose *Restart and delete*.

## How the encryption works (plain English)

1. **Your password becomes a key.** Passwords are too short and predictable to use as an
   encryption key directly. PBKDF2-HMAC-SHA256 mixes the password with a random 16-byte
   **salt** 600,000 times to produce a 256-bit key. The repetition makes every password
   guess slow for an attacker (about 0.2 seconds each on a typical laptop, instead of a few
   nanoseconds). You only pay that delay once per file. The salt
   means the same password gives a different key for every file, so attackers can't use
   precomputed tables.
2. **The file is encrypted in 64 KB pieces ("segments").** Each segment is encrypted with
   **AES-256-GCM**. GCM both hides the data and adds a 16-byte **authentication tag**, a
   kind of tamper seal. If even one bit changes, or the password is wrong, the seal doesn't
   match and decryption stops. Working in pieces keeps memory use small for any file size.
3. **Every segment gets a unique number used once ("nonce").** It is made of 7 random bytes
   (the same for the whole file), the segment's position (4 bytes), and a flag that says
   "this is the last segment" (1 byte). Because position and "last" are sealed in, someone
   who **reorders, removes, cuts off, or adds** segments breaks the seals. Reusing a nonce
   with the same key would break GCM, and this design guarantees that never happens.
4. **The header is sealed too.** The 32-byte header (below) is fed into every segment's tag
   as "associated data", so changing any header byte is also detected.
5. **Output is written safely.** The result goes to a temporary file in the same folder. Only
   after everything succeeded is it renamed to the final name in one atomic step. If
   anything fails, or you press Cancel, the temporary file is deleted. You never get a
   half-written file, an existing file is only replaced on success, and the input file is
   never touched.

## File format

All numbers are big-endian.

| Offset | Size  | Field | Purpose |
|-------:|------:|-------|---------|
| 0      | 4     | `AENC` (ASCII) | "Magic" signature identifying the file type |
| 4      | 1     | Version (`1`) | Allows the format to change later |
| 5      | 4     | PBKDF2 iteration count | 600,000 for new files; decryption refuses more than 10,000,000 |
| 9      | 16    | Salt | Random per file; input to PBKDF2 |
| 25     | 7     | Nonce prefix | Random per file; first part of every segment nonce |
| 32     | ...   | Segments | Each = AES-GCM ciphertext + 16-byte tag |

- Every segment holds 64 KB (65,536 bytes) of data, except the last, which holds 0 to 64 KB.
  On disk a full segment is 65,552 bytes (data + tag).
- There is always at least one segment, even for an empty file.
- Nonce for segment *i* = `prefix (7 bytes) || i (4 bytes) || last ? 0x01 : 0x00 (1 byte)`.
- GCM associated data for every segment = the 32-byte header.
- So an encrypted file is `32 + original size + 16 × number of segments` bytes.

## Project structure

```
pom.xml                         Maven build (Java 11, FlatLaf, JUnit 5, fat jar)
mvnw, mvnw.cmd, .mvn/           Maven Wrapper (downloads Maven when needed)
src/main/java/in/aarya/encryptor/
  App.java                      Entry point: sets up the theme, opens the window
  crypto/                       Encryption logic; no Swing code at all
    FileCipher.java             Encrypt / decrypt / looksEncrypted
    CryptoException.java        Errors with user-friendly messages + a Reason code
    ProgressListener.java       Progress callback interface
  ui/                           Everything the user sees
    MainWindow.java             The window: layout, state, dialogs
    CipherWorker.java           Runs FileCipher on a background thread (SwingWorker)
    DropZone.java               Drag-and-drop / click-to-browse area
    StrengthMeter.java          Password strength bars
    PasswordStrength.java       The strength rating rules (testable, no Swing)
    OutputNames.java            Suggested save names (testable, no Swing)
    FileSizes.java, Icons.java, Theme.java
src/test/java/...               JUnit 5 tests (92 tests)
docs/screenshots/               Images used in this README
LICENSE                         MIT license
```

The crypto package knows nothing about the UI. That separation is why it can be tested
thoroughly and could be reused later (for example behind a web or command-line interface).

## Limitations

- **A forgotten password means the file is lost forever.** There is no recovery, no
  backdoor, and no "reset". Store the password somewhere safe (e.g. a password manager).
- **The original file is not deleted after encrypting.** The app only creates the `.enc`
  copy. If the goal is that nobody can read the original, you must delete it yourself, and
  even then normal deletion doesn't securely wipe it from the disk (especially on SSDs).
- **This is a learning project.** It uses standard, well-reviewed algorithms correctly to
  the best of my knowledge, but it has not had an independent security review. For very
  sensitive data, use established tools such as **[VeraCrypt](https://veracrypt.io)** or
  **[7-Zip](https://www.7-zip.org)** (AES-256 archives).
- The file **name and approximate size are not hidden**: `report.pdf.enc` shows the original
  name, and the encrypted file is only slightly larger than the original.
- Java can't guarantee that passwords are wiped from memory. The app keeps them in `char[]`
  and clears its own copies, but Swing and the JVM may keep internal copies for a while.
- The strength meter is a rough estimate. A "Strong" rating is not a guarantee.
- One file at a time, and no folders: put several files or a folder into a `.zip` first.

## What changed from the original version

The first commit in git ("Original code as-is") contains the original two-file app, and each
rebuild step is its own commit, so you can follow the whole change with `git log --reverse`.
In short: the old "encryption" added a single number (the digit sum of the key) to every
byte, so there were only about 82 possible keys and `96`, `555` and `12345` were the same
key. It also didn't compile, loaded entire files into memory, and showed "completed" before
doing any work. All of that has been replaced.

## License

LockDrop is released under the [MIT License](LICENSE).

The release jar bundles [FlatLaf](https://github.com/JFormDesigner/FlatLaf), which is licensed
under the Apache License 2.0; its license text is included inside the jar
(`META-INF/LICENSE`).
