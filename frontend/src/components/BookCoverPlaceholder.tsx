import { BookOpen } from 'lucide-react'

interface BookCoverPlaceholderProps {
  title: string
  category?: string
  large?: boolean
}

export function BookCoverPlaceholder({ title, category, large = false }: BookCoverPlaceholderProps) {
  return (
    <div className={`book-cover${large ? ' book-cover-large' : ''}`} aria-hidden="true">
      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
        <span className="book-cover-category">{category || 'Library Book'}</span>
        <BookOpen size={large ? 24 : 18} opacity={0.85} />
      </div>
      <div className="book-cover-title">{title}</div>
    </div>
  )
}
