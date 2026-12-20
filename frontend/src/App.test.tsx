import { render, screen } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import { App } from './App';

describe('MUNA App', () => {
  it('renders MUNA branding, accessible bidder input, and create-room controls', () => {
    render(<App />);
    expect(screen.getByAltText('MUNA Art Auctions')).toBeInTheDocument();
    expect(screen.getByText('Welcome to MUNA')).toBeInTheDocument();
    expect(screen.getByLabelText('Your bidder name')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Create Test Auction' })).toBeInTheDocument();
  });
});
