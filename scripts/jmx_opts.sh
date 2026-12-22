# Shared JMX flags for jconsole / VisualVM (jvisualvm) against this JVM.
# Sourced by start_server.sh, run.sh, and the container entrypoint.
#
# In Kubernetes, set JMX_HOSTNAME (or POD_IP) to the pod IP so remote clients
# and in-cluster tools can complete the RMI handshake:
#   env:
#     - name: POD_IP
#       valueFrom: { fieldRef: { fieldPath: status.podIP } }
#     - name: JMX_HOSTNAME
#       valueFrom: { fieldRef: { fieldPath: status.podIP } }
#
# Same JMX and RMI port (default 9010) so a single containerPort / port-forward works:
#   kubectl port-forward pod/<name> 9010:9010
#   jconsole localhost:9010
# From inside the same pod:
#   jconsole localhost:9010
#   jvisualvm --openjmx localhost:9010

jmx_java_opts() {
  # Prints space-separated JVM flags, or nothing when JMX is disabled.
  local enabled="${JMX_ENABLED:-true}"
  case "${enabled}" in
    1|true|TRUE|yes|YES|on|ON) ;;
    *) return 0 ;;
  esac

  local port="${JMX_PORT:-9010}"
  local rmi_port="${JMX_RMI_PORT:-${port}}"
  # Do not fall back to container HOSTNAME — VisualVM outside the pod cannot use it.
  local hostname="${JMX_HOSTNAME:-${POD_IP:-127.0.0.1}}"
  local authenticate="${JMX_AUTHENTICATE:-false}"
  local ssl="${JMX_SSL:-false}"
  local local_only="${JMX_LOCAL_ONLY:-false}"

  printf '%s ' \
    "-Dcom.sun.management.jmxremote=true" \
    "-Dcom.sun.management.jmxremote.port=${port}" \
    "-Dcom.sun.management.jmxremote.rmi.port=${rmi_port}" \
    "-Dcom.sun.management.jmxremote.authenticate=${authenticate}" \
    "-Dcom.sun.management.jmxremote.ssl=${ssl}" \
    "-Dcom.sun.management.jmxremote.local.only=${local_only}" \
    "-Dcom.sun.management.jmxremote.host=0.0.0.0" \
    "-Djava.rmi.server.hostname=${hostname}"
}
