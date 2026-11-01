package com.github.auties00.beacon.apns.activation;

import com.dd.plist.NSData;
import com.dd.plist.NSDictionary;
import com.dd.plist.PropertyListParser;

import java.io.IOException;
import java.lang.System.Logger.Level;

/**
 * The result of a device activation.
 *
 * <p>Apple's activation endpoint at {@code albert.apple.com} answers with a {@code <Protocol>} property list; of its
 * content only the device certificate is kept.
 *
 * @param deviceCertificate the device certificate Apple issued, as it appears in the response; the array is not
 *                          copied
 */
public record ApnsActivationInfo(byte[] deviceCertificate) {
    /**
     * The logger of this class.
     */
    private static final System.Logger LOGGER = System.getLogger(ApnsActivationInfo.class.getName());

    /**
     * Parses the {@code <Protocol>} property list of an activation response.
     *
     * <p>The device certificate is the data value at the key path
     * {@code device-activation / activation-record / DeviceCertificate}; every other entry is ignored.
     *
     * @param plist the property list, in any format dd-plist reads
     * @return the activation result
     * @throws IOException if the property list is malformed or an entry of the key path is missing or of an
     *                     unexpected type
     */
    public static ApnsActivationInfo ofPlist(byte[] plist) throws IOException {
        try {
            var root = (NSDictionary) PropertyListParser.parse(plist);
            var deviceActivation = (NSDictionary) root.objectForKey("device-activation");
            var activationRecord = (NSDictionary) deviceActivation.objectForKey("activation-record");
            var deviceCertificate = (NSData) activationRecord.objectForKey("DeviceCertificate");
            var info = new ApnsActivationInfo(deviceCertificate.bytes());
            if (LOGGER.isLoggable(Level.DEBUG)) LOGGER.log(Level.DEBUG, "parsed device activation info, certificate bytes={0}", info.deviceCertificate().length);
            return info;
        } catch (Exception e) {
            if (LOGGER.isLoggable(Level.WARNING)) LOGGER.log(Level.WARNING, "cannot parse device activation info", e);
            throw new IOException("Cannot parse device activation info", e);
        }
    }
}
