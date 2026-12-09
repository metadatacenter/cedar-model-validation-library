#!/usr/bin/env python3

# Validate a JSON document against a JSON Schema. Exits 0 when the document is valid and 1 when it is not.

import argparse
import json
import sys

import jsonschema


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("-s", "--schema", help="JSON Schema file name", required=True)
    parser.add_argument("-i", "--instance", help="JSON instance file name", required=True)
    args = parser.parse_args()

    with open(args.schema) as schema_file:
        schema = json.load(schema_file)
    with open(args.instance) as instance_file:
        instance = json.load(instance_file)

    try:
        jsonschema.validate(instance, schema)
    except jsonschema.exceptions.ValidationError as error:
        sys.stdout.write("Resource is invalid\n")
        sys.stderr.write("[ERROR]: {}\n".format(error.message))
        return 1
    sys.stdout.write("Resource is valid\n")
    return 0


if __name__ == "__main__":
    sys.exit(main())
