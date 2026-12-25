import js from "@eslint/js";
import vue from "eslint-plugin-vue";
import ts from "typescript-eslint";

export default [
  js.configs.recommended,
  ...ts.configs.recommended,
  ...vue.configs["flat/essential"],
  {
    files: ["**/*.vue"],
    languageOptions: {
      globals: {
        confirm: "readonly",
        AbortController: "readonly",
        URLSearchParams: "readonly",
        setTimeout: "readonly",
        clearTimeout: "readonly",
        Event: "readonly",
        HTMLInputElement: "readonly",
        FormData: "readonly",
      },
      parserOptions: { parser: ts.parser },
    },
  },
];
