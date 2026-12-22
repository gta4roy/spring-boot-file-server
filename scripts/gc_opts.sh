# Unified JVM GC logging (Java 9+ / 27). Sourced by start_server.sh and run.sh.
#
# Default: rotate logs/gc.log (10 files × 10 MiB).
# Disable: GC_LOG_ENABLED=false
# Also print to stdout (kubectl logs): GC_LOG_STDOUT=true

gc_java_opts() {
  local enabled="${GC_LOG_ENABLED:-true}"
  case "${enabled}" in
    1|true|TRUE|yes|YES|on|ON) ;;
    *) return 0 ;;
  esac

  local file="${GC_LOG_FILE:-${ROOT:-.}/logs/gc.log}"
  local filecount="${GC_LOG_FILE_COUNT:-10}"
  local filesize="${GC_LOG_FILE_SIZE:-10M}"
  local stdout="${GC_LOG_STDOUT:-false}"

  mkdir -p "$(dirname "${file}")"

  # Decorators: wall clock, JVM uptime, level, tags — enough for VisualVM / gc analysis.
  local output="file=${file}:time,uptime,level,tags:filecount=${filecount},filesize=${filesize}"
  case "${stdout}" in
    1|true|TRUE|yes|YES|on|ON)
      output="stdout,${output}"
      ;;
  esac

  printf '%s ' "-Xlog:gc*,safepoint:${output}"
}
