package bench;

import java.util.List;
import java.util.UUID;

/** One way of answering the two questions an application asks. */
interface Engine {

	/** Fifty documents, newest first, and how many there are in all. */
	record Page(List<UUID> ids, long total) {
	}

	/** What a build cannot answer by itself, said in words for the report. */
	final class Unsupported extends RuntimeException {

		private static final long serialVersionUID = 1L;

		Unsupported(String why) {
			super(why);
		}

	}

	int PAGE = 50;

	String name();

	/** May the person do this to this document, and may they know it exists? */
	Model.Answer check(int tenant, int person, String action, Model.Doc doc) throws Exception;

	/** The first page of the documents the person may do this to. */
	Page list(int tenant, int person, String action) throws Exception;

	/** Takes a head assignment away, so that the next question can be asked about it. */
	void revoke(int tenant, Model.Head head) throws Exception;

	/** Puts it back. */
	void restore(int tenant, Model.Head head) throws Exception;

	/** Round trips to another process since the start: statements for SQL, requests for a service. */
	long roundTrips();

}
