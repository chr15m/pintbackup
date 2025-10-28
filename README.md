# Pint-backup

A command-line tool to back up your Pinterest boards and pins.

## Usage

Download the `pintbackup` single-file executable:

```bash
wget https://github.com/chr15m/pintbackup/releases/latest/download/pintbackup.mjs
chmod +x ./pintbackup.mjs

# Optional: move to your path for easy access e.g.:
# mv ./pintbackup.mjs ~/bin
```

Or you can use `npm install pintbackup` and then `npx pintbackup` in a Node project.

The script is written in ClojureScript and runs with `nbb`.

### List boards

To list all boards for a given user:

```bash
pintbackup.mjs <username>
```

### Download a board

To download all pins from a specific board:

```bash
pintbackup.mjs <username> "Board Name"
```

This will create a directory structure like `<username>/<Board Name>/` and save each pin's data as a JSON file and its image.

### Download all boards

To download all pins from all boards for a user:

```bash
pintbackup.mjs <username> --all
```

This will create a directory structure like `<username>/<Board Name>/` for each board and save each pin's data as a JSON file and its image.

The script will only download files that don't already exist, so you can run it multiple times to keep your backup up to date.
