import { render, screen } from '@testing-library/react';
import { describe, expect, it, vi } from 'vitest';
import { App } from './App';

describe('MUNA Gallery App', () => {
  it('renders the minimal MUNA catalog from server-side catalog-service search', async () => {
    const now = new Date().toISOString();
    const future = new Date(Date.now() + 3_600_000).toISOString();
    vi.stubGlobal(
      'fetch',
      vi.fn().mockImplementation(async (url: string) => {
        if (url.startsWith('/api/auctions')) {
          return {
            ok: true,
            status: 200,
            text: async () =>
              JSON.stringify({
                items: [
                  {
                    auctionId: 'c1000001-0000-4000-8000-000000000001',
                    artworkId: '11111111-1111-4111-8111-111111111101',
                    lotNumber: 'LOT 01',
                    title: 'Solstice Over Ochre Hills',
                    artistId: 'elena-rostova',
                    artistName: 'Elena Rostova',
                    medium: 'Oil on Linen',
                    style: 'Impressionist Oil',
                    dimensions: '36 × 48 in',
                    description: 'Original oil painting',
                    imageUrl: '/api/artworks/11111111-1111-4111-8111-111111111101/image',
                    startingPrice: 1400,
                    reservePrice: 1450,
                    currentPrice: 1450,
                    highestBidderId: null,
                    bidCount: 0,
                    status: 'OPEN',
                    startTimeUtc: now,
                    endTimeUtc: future,
                  },
                  {
                    auctionId: 'c1000001-0000-4000-8000-000000000002',
                    artworkId: '11111111-1111-4111-8111-111111111102',
                    lotNumber: 'LOT 02',
                    title: 'Morning Harbor Mist',
                    artistId: 'marcus-vance',
                    artistName: 'Marcus Vance',
                    medium: 'Acrylic on Canvas',
                    style: 'Coastal Acrylic',
                    dimensions: '24 × 32 in',
                    description: 'Coastal study',
                    imageUrl: '/api/artworks/11111111-1111-4111-8111-111111111102/image',
                    startingPrice: 980,
                    reservePrice: 1100,
                    currentPrice: 980,
                    highestBidderId: null,
                    bidCount: 0,
                    status: 'OPEN',
                    startTimeUtc: now,
                    endTimeUtc: future,
                  },
                ],
                page: 0,
                size: 12,
                totalElements: 2,
                totalPages: 1,
                serverTimeUtc: now,
              }),
          };
        }
        if (url.startsWith('/api/profiles')) {
          return {
            ok: true,
            status: 200,
            text: async () =>
              JSON.stringify([
                { id: 'a0000000-0000-4000-8000-000000000001', displayName: 'Maya Rivera', createdAtUtc: now },
                { id: 'a0000000-0000-4000-8000-000000000002', displayName: 'Daniel Cohen', createdAtUtc: now },
              ]),
          };
        }
        return {
          ok: true,
          status: 200,
          text: async () => JSON.stringify({ auctionIds: [], notifications: [], unreadCount: 0 }),
        };
      }),
    );

    render(<App />);
    expect(screen.getByAltText('MUNA')).toBeInTheDocument();
    expect(screen.queryByText('Direct-to-Collector Gallery')).not.toBeInTheDocument();
    expect(screen.queryByText('Unified Clock')).not.toBeInTheDocument();
    expect(await screen.findByText('Solstice Over Ochre Hills')).toBeInTheDocument();
    expect(screen.getByText('More Live Lots')).toBeInTheDocument();
    expect(await screen.findByText('Morning Harbor Mist')).toBeInTheDocument();
  });
});
