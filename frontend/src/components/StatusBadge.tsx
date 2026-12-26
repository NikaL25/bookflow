interface StatusBadgeProps {
  status: string
}

export function StatusBadge({ status }: StatusBadgeProps) {
  const normalized = status.toUpperCase()
  let variant = 'badge-neutral'

  if (['AVAILABLE', 'READY_FOR_PICKUP', 'ACTIVE', 'ENABLED', 'FULFILLED'].includes(normalized)) {
    variant = 'badge-success'
  } else if (['WAITING', 'RESERVED', 'MAINTENANCE'].includes(normalized)) {
    variant = 'badge-warning'
  } else if (['OVERDUE', 'LOST', 'DISABLED', 'EXPIRED'].includes(normalized)) {
    variant = 'badge-danger'
  } else if (['LOANED', 'RETURNED', 'ADMIN', 'USER'].includes(normalized)) {
    variant = 'badge-info'
  }

  return <span className={`badge ${variant}`}>{status.replace(/_/g, ' ')}</span>
}
