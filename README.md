# Campus Notice Search

A local Java search tool for campus notices. Type a phrase such as “merit scholarship renewal” and get the five most relevant notices with their titles and text. The included dataset is synthetic.

## Quick start

Install JDK 21 or newer and run from the repository folder:

```sh
java CampusSearch.java "campus shuttle departure"
java CampusSearch.java --self-test
```

To use your own data, pass a UTF-8 TSV file as the second argument. Each row is `id<TAB>title<TAB>body`, with a unique ID. Start comment lines with `#`. No dependencies, server, credentials, or network access are needed.

## How it works

- Tokenizes text and builds an inverted index from terms to document IDs and frequencies.
- Scores only documents that match at least one query term using BM25, with a small boost for title matches.
- Ranks ties by document ID to keep results consistent across runs.
- Evaluates ranking with labeled synthetic queries and checks empty searches, missing terms, normalization, result limits, and tie ordering.

The test prints top-1 matches and mean reciprocal rank at five (MRR@5). This checks the included sample, not search quality on a real campus. The project does not crawl websites or extract text from PDFs.
