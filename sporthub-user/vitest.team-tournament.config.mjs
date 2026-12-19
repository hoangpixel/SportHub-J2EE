import { defineConfig, mergeConfig } from 'vitest/config';
import base from './vitest.config.mjs';

// Focused offline verification must not discover/read local .env files.
export default mergeConfig(base, defineConfig({ envDir: false }));
