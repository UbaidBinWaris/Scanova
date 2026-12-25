'use client';

import type { Document } from '@scanova/contracts/documents';
import type { ReactNode } from 'react';
import { Button } from '@/components/ui/button';
import { StarIcon } from '@/components/ui/icons';
import { cn } from '@/lib/cn';
import { setDocumentFavorite } from '@/server/actions/documents';
import { useDocumentUpdate } from './use-document-update';

/** A star that marks the document as a favourite, or takes the mark away. */
export function FavoriteButton({ document }: { document: Document }): ReactNode {
  const { pending, run } = useDocumentUpdate();
  const { favorite } = document;
  return (
    <Button
      variant="ghost"
      size="icon"
      disabled={pending}
      aria-pressed={favorite}
      aria-label={`Favourite: ${document.title}`}
      title={favorite ? 'Remove from favourites' : 'Add to favourites'}
      onClick={() => {
        run(() => setDocumentFavorite({ id: document.id, favorite: !favorite }), {
          done: favorite ? 'Removed from favourites' : 'Added to favourites',
        });
      }}
    >
      <StarIcon
        className={cn(favorite ? 'text-tertiary' : 'text-muted-foreground')}
        fill={favorite ? 'currentColor' : 'none'}
      />
    </Button>
  );
}
