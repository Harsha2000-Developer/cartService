package com.ecommerce.cartservice.service;

import com.ecommerce.cartservice.model.ProductCopy;
import com.ecommerce.cartservice.model.UserCopy;
import com.ecommerce.cartservice.repository.ProductCopyRepository;
import com.ecommerce.cartservice.repository.UserCopyRepository;
import java.math.BigDecimal;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Keeps the local copies of users and products in step with their events. */
@Slf4j
@Service
@RequiredArgsConstructor
public class UserAndProductCopyService {

    private final UserCopyRepository userCopyRepository;
    private final ProductCopyRepository productCopyRepository;

    /**
     * Records that a user has a profile, or updates their name.
     *
     * @param userId user ID
     * @param name display name
     */
    @Transactional
    public void saveUserCopy(UUID userId, String name) {
        userCopyRepository.findById(userId).ifPresentOrElse(user -> user.rename(name),
                () -> userCopyRepository.save(new UserCopy(userId, name)));
        log.debug("Saved local copy of user {}", userId);
    }

    /**
     * Applies a product snapshot; older revisions are ignored.
     *
     * @param productId product ID
     * @param name display name
     * @param price unit price
     * @param active whether it is on sale
     * @param revision snapshot revision
     */
    @Transactional
    public void saveProductCopy(UUID productId, String name, BigDecimal price, boolean active, long revision) {
        productCopyRepository.findById(productId).ifPresentOrElse(product -> product.apply(name, price, active, revision),
                () -> productCopyRepository.save(new ProductCopy(productId, name, price, active, revision)));
        log.debug("Saved local copy of product {} (revision {}, active={})", productId, revision, active);
    }
}
