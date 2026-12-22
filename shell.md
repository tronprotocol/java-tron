# Quick Start Scripting Tool

# Introduction

Using the `start.sh` script, you can quickly and easily run and build java-tron.

If you already downloaded the `FullNode.jar`, you can use `start.sh` to run it, or if you have not downloaded java-tron source code or jar packages, you can use `start.sh` to download the source code, compile, run or get the latest release version in the form of a `jar package ` and run.

The script is available in the java-tron project at [github](https://github.com/tronprotocol/java-tron), or if you need a separate script: [start.sh](https://github.com/tronprotocol/java-tron/blob/develop/start.sh)

The script runs on x86_64 with JDK 8 and on ARM64 with JDK 17. It picks the JVM options for the Java version it finds, and downloads the release jars built for that architecture (`FullNode-aarch64.jar` on ARM64).

Downloaded release jars are verified against the GPG signature published with each release, made by the key listed under "Integrity Check" in the [README](./README.md), so `gpg` must be installed; a jar that fails verification is not used. A signature made by a revoked release key fails verification. The mainnet config is downloaded from java-tron and the Nile testnet config from [nile-testnet](https://github.com/tron-nile-testnet/nile-testnet).

For each download the release key is fetched by its fingerprint from keys.openpgp.org, or from keyserver.ubuntu.com if the first server does not answer, so installing a release jar needs outbound HTTPS access (port 443) to one of these key servers. If neither can be reached, the signature cannot be checked and the downloaded jar is removed.

The fingerprint of the release key is written into the script. This protects against tampered release files, but not against a compromise of this repository, which hosts both the script and the release files: a `start.sh` taken from a compromised repository could carry a different fingerprint.

***

# Usage

## Working directory

Run `start.sh` from the node directory. By default the script uses `FullNode.jar`, `config.conf` and `output-directory` in the directory it is run from (for example `/data`), not the one that contains it, and writes `start.log`, the pid file and the logs there.

```
cd /data
sh start.sh --run
```

From another directory, `/data/start.sh --run` exits with `jar file FullNode.jar not exist`.

## Examples

* Start the `FullNode.jar` (`start.sh`, `config.conf` and `FullNode.jar` in the same directory.)

  ```
  sh start.sh --run
  ```
  
  Start the service with options.
  
  ```
  sh start.sh --run -j /data/FullNode.jar -c /data/config.conf -d /data/output-directory
  ```
  
* Stop the `FullNode.jar`

  ```
  sh start.sh --stop
  ```

  `--run` records the process id in `<jar name>.pid` (`FullNode.jar.pid` by default) next to `start.log`, and `--stop` reads it. Run `--stop` in the directory the node was started from, with the same `-j` name if one was given. After `--release` or `-cb` the node runs in `FullNode/`; `--stop` finds it there from the parent directory as well.

  `--stop` stops only a process whose working directory is that directory (read from `/proc` on Linux or with `lsof` on macOS), so nodes with the same jar name in other directories keep running, and a pid file whose process runs elsewhere counts as a stopped node. When the working directory cannot be read or was deleted:

  - with a pid file, the recorded id is trusted, so it must belong to this node (for example, written into the pid file by hand);
  - without one (a node started by an earlier script, which left only `start.log`), `--stop` exits with an error if this user can signal the process: write its id to the pid file and run `--stop` again. A process this user cannot signal, such as another user's, only gets a warning, and `--run` still starts the node.

  If the node cannot be stopped (this user cannot signal it, or it still runs after `SIGKILL`), `--stop` exits with an error and `--run` does not start another node.

* Get the latest version of `FullNode.jar` and start it

  ```
  sh start.sh --release --run
  ```
  
* Clone the source code, compile `java-tron`, and generate `FullNode.jar` and start it

  ```
  sh start.sh -cb --run
  ```

* Select a supported network,default network `main`, optional network `test`,`private`
  ```
  sh start.sh --net test
  ```


## Options

### Service operation

* `--run` 

  start the service

* `--stop` or `-s`

  stop the service started from the current directory

* `--`

  Everything after it is passed to `FullNode.jar` unchanged. Options the script does not know are passed on as well, so `--` is only needed when a value of such an option looks like a script option or a jar name.

* `-c`

  Specify the configuration file, by default it will load the `config.conf` in the current directory

* `-d`

  Specify the database storage path. The default is `output-directory` in the directory the script is run from (`FullNode/` after `--release` or `-cb`).

* `-j`

  Specify the jar package, default value is the `FullNode.jar` in the current path.

* `-mem`

  Specify the maximum memory of the `FullNode.jar` service in`MB`, jvm's startup maximum memory will be adjusted according to this parameter.
  
* `--net`
    Select test (Nile) and private networks.

### build project

* `-cb`

  Clone the latest source code and compile.

* `--release`

  Get the latest released version of the `jar` package and the mainnet `config.conf` from github into `FullNode/`. The `config.conf` and `FullNode.jar` already there are replaced only after both are downloaded and the jar is verified; a `config.conf` that differs from the mainnet one is kept as `config.conf_bak`.

* `--upgrade`

  Replace the local `jar` package with the latest release; the previous one is kept as `FullNode.jar_bak`.

* `--download`

  Download the latest released `jar` package into the current directory without starting it.


### rebuild the manifest

* `-d`

  specify the `output-directory` db directory

* `-m`

  specify the minimum required manifest file size ，unit:M，default：128

* `-b`

  specify the batch manifest size,default：80000

* `-dr` or `--disable-rewrite-manifest`  
  disable rewrite manifest

***

## How to use

* Local mode

  Start the service using the local Jar package

* Online mode

  Get the latest code or latest release from github and start the service

### 1.local mode

Format:

```
sh start.sh [-j <jarName>] [-d <db database-directory>] [-c <configFile>] [[--run] | [--stop]]
```

**start service**

```
sh start.sh --run
```

**stop service**

```
sh start.sh --stop
```

### 2.online mode

* Get the latest release

* Clone the source code and build

**Get the latest release**

Format:

```
sh start.sh <[--release | -cb]> <--run> [-m <manifest size>] | [-b <batch size>] | [-d <db database-directory> | [-dr | --disable-rewrite-manifest]]
```

Get the latest released version.


```
sh start.sh --release --run
```

Following file structure will be generated after executing the above command and the `FullNode.jar` will be started. The node runs from `FullNode/`, so later `--run` commands are executed there with the copied script; `--stop` works both there and from the parent directory.

```
├── ...
├── FullNode/
    ├── config.conf
    ├── FullNode.jar
    ├── FullNode.jar.pid
    ├── start.log
    ├── start.sh
```

**Clone the source code and build**

Get the latest code from master branch of https://github.com/tronprotocol/java-tron and compile. 

After using this command, the "FullNode" directory will be created, the compiled file `FullNode.jar` and the configuration file will be copied to this directory

demo:

```
sh start.sh -cb --run
```

Following file structure will be created：

```
├── ...
├── java-tron
    ├── actuator/
    ├── chainbase/
    ├── common/
    ├── config/
    ├── consensus/    
    ├── crypto/
    ├── docker/
    ├── docs/
    ├── example/   
    ├── framework/
    ├── gradle/
    ├── plugins/
    ├── protocol/
    ├── config.conf
    ├── FullNode.jar
    ├── start.sh
    ├── README.md
    ├── ...
```

```
├── java-tron/
├── FullNode/
    |── config.conf
    ├── FullNode.jar
    ├── FullNode.jar.pid
    ├── start.log
    ├── start.sh
```

### 3. rebuild manifest tool

This tool provides the ability to reformat the manifest based on current database, Enabled by default. It applies to LevelDB only and is skipped on ARM64, which runs RocksDB.

1.Local mode:

```
sh start.sh --run -d /tmp/db/database -m 128 -b 64000
```

2.Online mode  

```
sh start.sh --release --run -d /tmp/db/database -m 128 -b 64000
```

For more design details, please refer to: [TIP298](https://github.com/tronprotocol/tips/issues/298) | [Leveldb Startup Optimization Plugins](https://github.com/tronprotocol/documentation-en/blob/master/docs/developers/archive-manifest.md)
