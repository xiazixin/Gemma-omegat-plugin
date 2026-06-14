# Gemma OmegaT Plugin

This plugin adds Gemma as a machine translation provider in OmegaT.

Reference architecture: https://github.com/xiazixin/deepseek-omegat-plugin

## Requirements

- OmegaT 6.0.0 or newer
- Java 11 (class version 55)
- A Gemini API key created in Google AI Studio: https://aistudio.google.com/api-keys

## Build

From the project root:

```bat
gradle build
```

The plugin jar is generated in `build/libs/`.

## Install

1. Copy `build/libs/gemma-omegat-plugin-1.0.0.jar` to OmegaT `plugins` directory.
2. Restart OmegaT.

## Configuration

In OmegaT machine translation settings:

- API key: paste the key you created in Google AI Studio
- Model: default is `gemma-4-31b-it`
- Base URL: default is `https://generativelanguage.googleapis.com/v1beta`

The plugin uses Google's hosted Gemini API. It does not fetch the key from AI Studio automatically; you create the key there and paste it into OmegaT.

You can also override with system properties:

- `gemma.api.key`
- `gemma.api.model`
- `gemma.api.url`
