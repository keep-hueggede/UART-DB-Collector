package Repository;

/**
 * Who is asking: admins see every device, users only the devices an admin
 * assigned to them and public ones, guests (no login) only public ones.
 */
public record Viewer(int userId, boolean admin) {

    /** Nobody is logged in; user ids start at 1, so nothing is ever assigned to it. */
    public static final Viewer GUEST = new Viewer(0, false);
}
