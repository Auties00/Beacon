package com.github.auties00.beacon.apns.courier;

import com.dd.plist.NSData;
import com.dd.plist.NSDictionary;
import com.dd.plist.NSNumber;
import com.dd.plist.NSString;
import com.dd.plist.PropertyListParser;

import java.io.IOException;
import java.io.InputStream;
import java.lang.System.Logger.Level;

/**
 * The courier addressing published in the APNs bag.
 *
 * <p>The bag is the property list Apple serves at {@code http://init-p01st.push.apple.com/bag}. Courier front ends
 * are named {@code <index>-<hostname>}, where {@code hostname} is the shared suffix (for example
 * {@code courier.push.apple.com}) and {@code index} is a positive number no greater than {@code hostCount}.
 *
 * @param hostCount the number of courier front ends, the {@code APNSCourierHostcount} entry of the bag
 * @param hostname  the host name suffix shared by the courier front ends, the {@code APNSCourierHostname} entry of
 *                  the bag
 */
public record ApnsBag(int hostCount, String hostname) {
    /**
     * The logger of this class.
     */
    private static final System.Logger LOGGER = System.getLogger(ApnsBag.class.getName());

    /**
     * Parses the response of the bag endpoint.
     *
     * <p>The response is a property list dictionary whose {@code bag} entry is a data value holding a second property
     * list, the bag itself. Entries of the bag other than {@code APNSCourierHostcount} and {@code APNSCourierHostname}
     * are ignored.
     *
     * @param plist the response body of the bag endpoint
     * @return the bag
     * @throws IOException if the stream cannot be read, either property list is malformed, or an entry is missing or
     *                     of an unexpected type
     */
    public static ApnsBag ofPlist(InputStream plist) throws IOException {
        try {
            var outer = (NSDictionary) PropertyListParser.parse(plist);
            var bagData = (NSData) outer.objectForKey("bag");
            var bag = (NSDictionary) PropertyListParser.parse(bagData.bytes());
            var hostCount = ((NSNumber) bag.objectForKey("APNSCourierHostcount")).intValue();
            var hostname = ((NSString) bag.objectForKey("APNSCourierHostname")).getContent();
            var result = new ApnsBag(hostCount, hostname);
            if (LOGGER.isLoggable(Level.DEBUG)) LOGGER.log(Level.DEBUG, "parsed apns bag, host count={0}, hostname={1}", hostCount, hostname);
            return result;
        } catch (Exception e) {
            if (LOGGER.isLoggable(Level.WARNING)) LOGGER.log(Level.WARNING, "cannot parse apns bag", e);
            throw new IOException("Cannot parse APNS bag", e);
        }
    }
}
