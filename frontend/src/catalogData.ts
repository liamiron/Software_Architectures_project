export interface CuratedLotMeta {
  auctionId: string;
  lotNumber: string;
  title: string;
  artistName: string;
  artistId: string;
  medium: string;
  dimensions: string;
  description: string;
  imageUrl: string;
  defaultStartingPrice: number;
  defaultReservePrice: number;
  defaultDurationMinutes: number;
  featured?: boolean;
}

export interface ArtworkPreset {
  id: string;
  label: string;
  imageUrl: string;
}

export const ARTWORK_PRESETS: ArtworkPreset[] = [
  { id: 'ochre-hills', label: 'Ochre Hills', imageUrl: '/artworks/solstice-ochre-hills.jpg' },
  { id: 'harbor-mist', label: 'Harbor Mist', imageUrl: '/artworks/morning-harbor-mist.jpg' },
  { id: 'wild-poppies', label: 'Wild Poppies', imageUrl: '/artworks/wild-poppies-stoneware.jpg' },
  { id: 'courtyard-sun', label: 'Courtyard Sun', imageUrl: '/artworks/courtyard-late-sun.jpg' },
];

export const CURATED_LOTS: CuratedLotMeta[] = [
  {
    auctionId: '11111111-1111-4111-8111-111111111101',
    lotNumber: 'LOT 01',
    title: 'Solstice Over Ochre Hills',
    artistName: 'Elena Rostova',
    artistId: 'elena-rostova',
    medium: 'Oil on Linen',
    dimensions: '36 × 48 in',
    description:
      'Original palette-knife oil painting on heavyweight Belgian linen, hand-signed and shipped directly from the artist’s studio in a custom archival crate.',
    imageUrl: '/artworks/solstice-ochre-hills.jpg',
    defaultStartingPrice: 1450,
    defaultReservePrice: 1450,
    defaultDurationMinutes: 9,
    featured: true,
  },
  {
    auctionId: '11111111-1111-4111-8111-111111111102',
    lotNumber: 'LOT 02',
    title: 'Morning Harbor Mist',
    artistName: 'Marcus Vance',
    artistId: 'marcus-vance',
    medium: 'Acrylic',
    dimensions: '24 × 30 in',
    description:
      'Atmospheric coastal study painted en plein air at dawn, framed in sustainably harvested natural ash.',
    imageUrl: '/artworks/morning-harbor-mist.jpg',
    defaultStartingPrice: 980,
    defaultReservePrice: 1100,
    defaultDurationMinutes: 78,
  },
  {
    auctionId: '11111111-1111-4111-8111-111111111103',
    lotNumber: 'LOT 03',
    title: 'Wild Poppies in Stoneware',
    artistName: 'Clara Haddad',
    artistId: 'clara-haddad',
    medium: 'Oil on Linen',
    dimensions: '20 × 24 in',
    description:
      'Botanical still life in rich terracotta and warm ochre pigments on raw unprimed linen.',
    imageUrl: '/artworks/wild-poppies-stoneware.jpg',
    defaultStartingPrice: 1120,
    defaultReservePrice: 1200,
    defaultDurationMinutes: 222,
  },
  {
    auctionId: '11111111-1111-4111-8111-111111111114',
    lotNumber: 'LOT 04',
    title: 'Courtyard in Late Sun',
    artistName: 'Mateo Silva',
    artistId: 'mateo-silva',
    medium: 'Oil on Canvas',
    dimensions: '30 × 40 in',
    description:
      'Sun-drenched Mediterranean courtyard painted with expressive impasto brushwork and golden late-afternoon light.',
    imageUrl: '/artworks/courtyard-late-sun.jpg',
    defaultStartingPrice: 2350,
    defaultReservePrice: 2500,
    defaultDurationMinutes: 60 * 24 * 60, // Always open for 2 months (60 days)
  },
];

const CUSTOM_LOTS_KEY = 'muna_custom_lots_v1';
const WATCHLIST_KEY = 'muna_watchlist_v1';

export function loadCustomLots(): CuratedLotMeta[] {
  try {
    const raw = window.localStorage.getItem(CUSTOM_LOTS_KEY);
    return raw ? (JSON.parse(raw) as CuratedLotMeta[]) : [];
  } catch {
    return [];
  }
}

export function saveCustomLot(lot: CuratedLotMeta): CuratedLotMeta[] {
  const existing = loadCustomLots().filter((l) => l.auctionId !== lot.auctionId);
  const next = [lot, ...existing];
  try {
    window.localStorage.setItem(CUSTOM_LOTS_KEY, JSON.stringify(next));
  } catch {
    // ignore storage quota errors
  }
  return next;
}

export function loadWatchlist(): string[] {
  try {
    const raw = window.localStorage.getItem(WATCHLIST_KEY);
    if (raw) return JSON.parse(raw) as string[];
  } catch {
    // ignore
  }
  return [CURATED_LOTS[0].auctionId, CURATED_LOTS[2].auctionId];
}

export function saveWatchlist(ids: string[]) {
  try {
    window.localStorage.setItem(WATCHLIST_KEY, JSON.stringify(ids));
  } catch {
    // ignore
  }
}
