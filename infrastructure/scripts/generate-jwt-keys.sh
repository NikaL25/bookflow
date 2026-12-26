#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT_DIR="$(cd "${SCRIPT_DIR}/../.." && pwd)"
KEYS_DIR="${ROOT_DIR}/infrastructure/keys"

mkdir -p "${KEYS_DIR}"

if [[ -f "${KEYS_DIR}/private.pem" && -f "${KEYS_DIR}/public.pem" ]]; then
  echo "[BookFlow] RSA key pair already exists in ${KEYS_DIR}."
else
  echo "[BookFlow] Generating 2048-bit RSA key pair (PKCS#8 private + X.509 public)..."
  openssl genpkey -algorithm RSA -out "${KEYS_DIR}/private.pem" -pkeyopt rsa_keygen_bits:2048
  openssl rsa -pubout -in "${KEYS_DIR}/private.pem" -out "${KEYS_DIR}/public.pem"
  chmod 600 "${KEYS_DIR}/private.pem"
  chmod 644 "${KEYS_DIR}/public.pem"
  echo "[BookFlow] Keys written to ${KEYS_DIR}/private.pem and ${KEYS_DIR}/public.pem"
fi

if [[ ! -f "${ROOT_DIR}/.env" ]]; then
  cp "${ROOT_DIR}/.env.example" "${ROOT_DIR}/.env"
  echo "[BookFlow] Created .env from .env.example (remember to customize secrets for non-dev environments)."
fi
