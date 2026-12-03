import '@testing-library/jest-dom/vitest';
import { afterEach, vi } from 'vitest';
import { cleanup } from '@testing-library/react';
import { resetListScroll } from '../hooks/useListScroll';
import { resetResume } from '../util/timelinePosition';

class NoopIntersectionObserver {
  observe = vi.fn();
  unobserve = vi.fn();
  disconnect = vi.fn();
}
vi.stubGlobal('IntersectionObserver', NoopIntersectionObserver);

afterEach(() => {
  cleanup();
  sessionStorage.clear();
  localStorage.clear();
  resetListScroll();
  resetResume();
  vi.restoreAllMocks();
});

// jsdom does not implement the modal dialog API.
HTMLDialogElement.prototype.showModal = function showModal(this: HTMLDialogElement) {
  this.open = true;
};
HTMLDialogElement.prototype.close = function close(this: HTMLDialogElement) {
  this.open = false;
  this.dispatchEvent(new Event('close'));
};
