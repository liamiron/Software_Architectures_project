import { render, screen } from '@testing-library/react';
import { describe, expect, it, vi } from 'vitest';
import { App } from './App';

describe('MUNA Gallery App', () => {
  it('renders the minimal MUNA catalog with logo, featured lot, and live lots', () => {
    vi.stubGlobal(
      'fetch',
      vi.fn().mockResolvedValue({
        ok: false,
        status: 404,
        text: async () => JSON.stringify({ code: 'AUCTION_NOT_FOUND', detail: 'Not found' }),
      }),
    );

    render(<App />);
    expect(screen.getByAltText('MUNA')).toBeInTheDocument();
    expect(screen.queryByText('Direct-to-Collector Gallery')).not.toBeInTheDocument();
    expect(screen.queryByText('Unified Clock')).not.toBeInTheDocument();
    expect(screen.getByText('Solstice Over Ochre Hills')).toBeInTheDocument();
    expect(screen.getByText('More Live Lots')).toBeInTheDocument();
    expect(screen.getByText('Morning Harbor Mist')).toBeInTheDocument();
  });
});
