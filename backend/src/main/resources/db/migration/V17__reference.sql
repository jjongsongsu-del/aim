CREATE TABLE mdm_ref_book (
 id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
 source text UNIQUE,
 group_nm text NOT NULL,
 name text NOT NULL,
 enabled boolean NOT NULL DEFAULT true,
 entries integer NOT NULL DEFAULT 0,
 UNIQUE(group_nm,name)
);
INSERT INTO mdm_ref_book(source,group_nm,name) VALUES
 ('opendict','국어사전','우리말샘'),('stdict','국어사전','표준국어대사전'),('krdict','국어사전','한국어기초사전');
CREATE FUNCTION mdm_ref_key(text) RETURNS text LANGUAGE sql IMMUTABLE AS $$
 SELECT lower(translate($1,' -^·ㆍ',''))
$$;
CREATE TABLE mdm_ref_entry (
 id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
 book bigint NOT NULL REFERENCES mdm_ref_book(id),
 kind text NOT NULL CHECK(kind IN ('ALL','WORD','TERM','DOMAIN','CODE')),
 name text NOT NULL,
 search_key text COLLATE "C" GENERATED ALWAYS AS (mdm_ref_key(name)) STORED,
 english text NOT NULL DEFAULT '',
 abbr text NOT NULL DEFAULT '',
 description text NOT NULL DEFAULT '',
 pos text NOT NULL DEFAULT '',
 original text,
 sense integer,
 enabled boolean NOT NULL DEFAULT true
);
CREATE INDEX mdm_ref_search ON mdm_ref_entry(search_key,book,id);
CREATE INDEX mdm_ref_book_idx ON mdm_ref_entry(book,id);
