#!/bin/sh
# Test double of the docker command. It answers from the files <command>-<subcommand>.output and .error next to it.
folder=$(dirname "$0")
printf '%s\n' "$*" >> "$folder/commands.txt"
if [ -f "$folder/$1-$2.output" ]; then
  cat "$folder/$1-$2.output"
fi
if [ -f "$folder/$1-$2.error" ]; then
  cat "$folder/$1-$2.error" >&2
  exit 1
fi
