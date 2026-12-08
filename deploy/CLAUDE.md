# Deploy conventions

- Containers: non root, read only root filesystem, `cap_drop: ALL`, `no-new-privileges`, RuntimeDefault seccomp.
  Writable paths are tmpfs or emptyDir only.
- The owner role runs migrations. The runtime role only reads and writes rows. Never give the runtime role DDL.
- Secrets come from `.env` (compose) or `secret.yaml` (Kubernetes), and both are git ignored. Never commit a real one.
- Only `secret.example.yaml` is committed. CI applies manifests by name, never with a glob, so the example cannot
  overwrite the real secret.
- Validate every change with `kubeconform -strict`. Keep `replicas: 1` for the backend. See DECISIONS D6.
